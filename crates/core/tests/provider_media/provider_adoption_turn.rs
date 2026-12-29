use hito_core::test_support::content_service as fixture;
use hito_core::test_support::hang_guard::HANG_CEILING;
use hito_core::test_support::support;
use hito_core::{AdoptProviderRecording, InstallPlugin, OfferPluginService, ProviderSearch};
use serde_json::json;
use std::time::Duration;

#[tokio::test]
async fn adding_a_result_waits_for_a_search_of_the_same_account_instead_of_refusing() {
    let server = fixture::ProviderServer::start().await;
    let (_dir, hito, actor, _library, _music) = support::library("adoption-turn-host").await;
    server
        .reply(
            "v1/manifest",
            json!({"id": "org.hito.turn-fixture", "name": "Turn fixture", "protocol_version": 1,
                "capabilities": ["search", "sources", "metadata"]}),
        )
        .await;
    let service = hito
        .plugins
        .offer_service(
            &actor,
            OfferPluginService {
                name: "Turn fixture".into(),
                base_url: server.url.clone(),
            },
        )
        .await
        .unwrap();
    let installed = hito
        .plugins
        .install(
            &actor,
            InstallPlugin {
                accept_manifest_digest: None,
                service_id: service.id,
                service_revision: service.revision,
                bearer_token: None,
            },
        )
        .await
        .unwrap();
    server
        .reply("v1/search", json!({"items": [], "next_cursor": null}))
        .await;
    server
        .recording_reply(
            "v1/recordings/detail",
            "chosen",
            json!({"id": "chosen", "title": "Chosen song", "artist": "Fixture artist", "duration_ms": 1_000}),
        )
        .await;
    server
        .recording_reply(
            "v1/sources",
            "chosen",
            json!({"items": [{"id": "chosen/audio", "label": "Owned audio", "ready": true}]}),
        )
        .await;
    let gate = server.hold("v1/search").await;
    let search = hito.catalog.search_provider(
        &actor,
        &installed.id,
        ProviderSearch {
            installation_revision: installed.revision,
            query: "similar songs".into(),
            cursor: None,
            limit: 10,
        },
    );
    let add = async {
        gate.entered().await;
        let add = hito.catalog.adopt_provider(
            &actor,
            &installed.id,
            AdoptProviderRecording {
                installation_revision: installed.revision,
                provider_recording_id: "chosen".into(),
            },
        );
        tokio::pin!(add);
        let waiting = tokio::time::timeout(Duration::from_millis(250), &mut add).await;
        assert!(
            waiting.is_err(),
            "an add must wait for its turn while the search is held"
        );
        assert!(
            server.requests("v1/recordings/detail").await.is_empty(),
            "the service must still receive one request at a time from this account"
        );
        gate.open();
        add.await
    };
    let (searched, added) =
        tokio::time::timeout(HANG_CEILING, async { tokio::join!(search, add) })
            .await
            .unwrap();
    assert!(searched.is_ok());
    let added = added.unwrap();
    assert_eq!(added.title, "Chosen song");
    assert!(added.available);
}
