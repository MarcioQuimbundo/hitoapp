use super::artwork::{ArtworkQuery, library_cover};
use crate::{
    auth::Account,
    error::{ApiResult, ErrorResponse},
    extract::QueryParams,
};
use axum::{
    Json,
    extract::{Path, State},
    http::{HeaderMap, StatusCode},
    response::Response,
};
use hito_core::{ArtworkAvailability, PlaylistArtworkFetch, Services};

#[utoipa::path(get, path = "/api/v1/playlists/{id}/artwork/availability", operation_id = "playlist_artwork_availability",
    params(("id" = String, Path)), security(("session" = []), ("bearer" = [])), responses(
    (status = 200, body = ArtworkAvailability), (status = 401, body = ErrorResponse),
    (status = 403, body = ErrorResponse), (status = 404, body = ErrorResponse),
    (status = 500, body = ErrorResponse),
))]
pub async fn availability(
    State(services): State<Services>,
    Account(actor): Account,
    Path(id): Path<String>,
) -> ApiResult<Json<ArtworkAvailability>> {
    Ok(Json(
        services
            .catalog
            .playlist_artwork_availability(&actor, &id)
            .await?,
    ))
}

#[utoipa::path(post, path = "/api/v1/playlists/{id}/artwork/fetch", operation_id = "fetch_playlist_artwork",
    params(("id" = String, Path)), security(("session" = []), ("bearer" = [])), responses(
    (status = 202, body = PlaylistArtworkFetch), (status = 401, body = ErrorResponse),
    (status = 403, body = ErrorResponse), (status = 404, body = ErrorResponse),
    (status = 409, body = ErrorResponse), (status = 422, body = ErrorResponse),
    (status = 429, body = ErrorResponse, headers(("Retry-After" = String, description = "Retry after this many seconds"))),
    (status = 500, body = ErrorResponse),
))]
pub async fn enqueue(
    State(services): State<Services>,
    Account(actor): Account,
    Path(id): Path<String>,
) -> ApiResult<(StatusCode, Json<PlaylistArtworkFetch>)> {
    Ok((
        StatusCode::ACCEPTED,
        Json(
            services
                .catalog
                .enqueue_playlist_artwork(&actor, &id)
                .await?,
        ),
    ))
}

#[utoipa::path(get, path = "/api/v1/playlist-artwork-fetches/{id}", operation_id = "playlist_artwork_fetch",
    params(("id" = String, Path)), security(("session" = []), ("bearer" = [])), responses(
    (status = 200, body = PlaylistArtworkFetch), (status = 401, body = ErrorResponse),
    (status = 403, body = ErrorResponse), (status = 404, body = ErrorResponse),
    (status = 500, body = ErrorResponse),
))]
pub async fn receipt(
    State(services): State<Services>,
    Account(actor): Account,
    Path(id): Path<String>,
) -> ApiResult<Json<PlaylistArtworkFetch>> {
    Ok(Json(
        services.catalog.playlist_artwork_fetch(&actor, &id).await?,
    ))
}

#[utoipa::path(get, path = "/api/v1/playlists/{id}/artwork", operation_id = "playlist_artwork",
    params(("id" = String, Path), ArtworkQuery), security(("session" = []), ("bearer" = [])), responses(
    (status = 200, description = "Privately retained cover of this imported playlist",
        content(("image/png"), ("image/jpeg"), ("image/gif"), ("image/webp")),
        headers(("ETag" = String, description = "The version of this cover at this size"),
            ("Cache-Control" = String, description = "private, no-cache"))),
    (status = 304, description = "The cover has not changed"),
    (status = 400, description = "The size is not small, medium or large", body = ErrorResponse),
    (status = 401, body = ErrorResponse), (status = 403, body = ErrorResponse),
    (status = 404, body = ErrorResponse), (status = 500, body = ErrorResponse),
))]
pub async fn image(
    State(services): State<Services>,
    Account(actor): Account,
    Path(id): Path<String>,
    QueryParams(query): QueryParams<ArtworkQuery>,
    headers: HeaderMap,
) -> ApiResult<Response> {
    let artwork = services.catalog.playlist_artwork(&actor, &id).await?;
    library_cover(&services, artwork, query.size, &headers).await
}
