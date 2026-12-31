use super::{Catalog, resolution::song_key};
use crate::{
    Actor, Error, Recording, Result, Search, catalog::readable_recordings_on, plugins::Operation,
};
use hito_plugin_sdk::{Capability, ProviderRecording, SearchPage, SearchRequest};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use utoipa::ToSchema;
use uuid::Uuid;

const COMPARED_LIBRARY_MATCHES: i64 = 200;

#[derive(Deserialize, ToSchema)]
#[serde(deny_unknown_fields)]
pub struct ProviderSearch {
    pub installation_revision: i64,
    pub query: String,
    pub cursor: Option<String>,
    pub limit: u16,
}

#[derive(Serialize, ToSchema)]
pub struct ServiceSearchPage {
    pub items: Vec<ServiceSearchResult>,
    pub next_cursor: Option<String>,
}

#[derive(Serialize, ToSchema)]
pub struct ServiceSearchResult {
    #[serde(flatten)]
    pub details: ProviderRecording,
    pub song: Option<String>,
    pub recording: Option<Recording>,
}

impl Catalog {
    #[tracing::instrument(level = "info", skip_all, err(Debug), fields(account_id = actor.id()))]
    pub async fn search_provider(
        &self,
        actor: &Actor,
        installation: &str,
        request: ProviderSearch,
    ) -> Result<ServiceSearchPage> {
        let (operation, search) = self.service_search(actor, installation, request).await?;
        let page = operation.listener_search(&search).await?;
        let page = self.searched(&operation, page).await?;
        let mut known = self.saved_from(actor, installation, &page.items).await?;
        let owned = self.library_songs(actor, search.query).await?;
        Ok(ServiceSearchPage {
            next_cursor: page.next_cursor,
            items: page
                .items
                .into_iter()
                .map(|details| {
                    let song = song_key(
                        &details.title,
                        &details.artist,
                        details
                            .release
                            .as_ref()
                            .map(|release| release.title.as_str()),
                    );
                    let recording = known
                        .remove(&details.id)
                        .or_else(|| song.as_ref().and_then(|song| owned.get(song).cloned()));
                    ServiceSearchResult {
                        details,
                        song,
                        recording,
                    }
                })
                .collect(),
        })
    }

    pub(super) async fn background_search(
        &self,
        actor: &Actor,
        installation: &str,
        request: ProviderSearch,
    ) -> Result<SearchPage> {
        let (operation, search) = self.service_search(actor, installation, request).await?;
        let page = operation.search(&search).await?;
        self.searched(&operation, page).await
    }

    async fn service_search(
        &self,
        actor: &Actor,
        installation: &str,
        request: ProviderSearch,
    ) -> Result<(Operation, SearchRequest)> {
        let search = SearchRequest {
            query: request.query,
            cursor: request.cursor,
            limit: request.limit,
        };
        search
            .validate()
            .map_err(|message| Error::Invalid(message.into()))?;
        let operation = self
            .plugins
            .operation(
                actor,
                installation,
                request.installation_revision,
                &[Capability::Search],
            )
            .await?;
        Ok((operation, search))
    }

    async fn searched(&self, operation: &Operation, page: SearchPage) -> Result<SearchPage> {
        let mut connection = self.store.pool.acquire().await?;
        operation.recheck(&mut connection).await?;
        tracing::info!(
            count = page.items.len(),
            has_more = page.next_cursor.is_some(),
            "Provider search completed"
        );
        Ok(page)
    }

    async fn saved_from(
        &self,
        actor: &Actor,
        installation: &str,
        items: &[ProviderRecording],
    ) -> Result<HashMap<String, Recording>> {
        let ids = serde_json::to_string(&items.iter().map(|item| &item.id).collect::<Vec<_>>())
            .map_err(|_| Error::Internal("Search results could not be compared".into()))?;
        let mut connection = self.store.pool.acquire().await?;
        let saved: Vec<(String, String)> = sqlx::query_as(
            "SELECT provider_recording_id, recording_id FROM provider_items
                WHERE installation_id = ? AND retired = 0 AND recording_id IS NOT NULL
                    AND provider_recording_id IN (SELECT value FROM json_each(?))",
        )
        .bind(installation)
        .bind(ids)
        .fetch_all(&mut *connection)
        .await?;
        let recordings = saved
            .iter()
            .filter_map(|(_, recording)| Uuid::parse_str(recording).ok())
            .collect::<Vec<_>>();
        let readable = readable_recordings_on(&mut connection, &self.host, actor, &recordings)
            .await?
            .into_iter()
            .filter(playable)
            .map(|recording| (recording.id.clone(), recording))
            .collect::<HashMap<_, _>>();
        Ok(saved
            .into_iter()
            .filter_map(|(item, recording)| Some((item, readable.get(&recording)?.clone())))
            .collect())
    }

    async fn library_songs(
        &self,
        actor: &Actor,
        query: String,
    ) -> Result<HashMap<String, Recording>> {
        let matches = self
            .recordings(
                actor,
                Search {
                    q: Some(query),
                    limit: Some(COMPARED_LIBRARY_MATCHES),
                    ..Default::default()
                },
            )
            .await?;
        let mut songs = HashMap::with_capacity(matches.items.len());
        for recording in matches.items.into_iter().filter(playable) {
            if let Some(song) = song_key(
                &recording.title,
                &recording.artist,
                recording.album.as_deref(),
            ) {
                songs.entry(song).or_insert(recording);
            }
        }
        Ok(songs)
    }
}

fn playable(recording: &Recording) -> bool {
    recording.available || recording.plays_from_services
}
