use super::{Artwork, rendition};
use crate::{Catalog, Error, Result};
use serde::Deserialize;
use sha2::{Digest, Sha256};
use std::{
    collections::VecDeque,
    sync::{Arc, Mutex},
    time::Instant,
};
use tokio::sync::Semaphore;
use utoipa::ToSchema;

const CACHE_BYTES: usize = 32 * 1024 * 1024;
const WORKERS: usize = 2;

#[derive(Clone, Copy, Debug, Deserialize, PartialEq, Eq, ToSchema)]
#[serde(rename_all = "snake_case")]
pub enum ArtworkSize {
    Small,
    Medium,
    Large,
}

impl ArtworkSize {
    fn edge(self) -> u32 {
        match self {
            Self::Small => 192,
            Self::Medium => 512,
            Self::Large => 1200,
        }
    }
}

#[derive(Clone)]
pub struct SizedArtwork {
    pub content_type: &'static str,
    pub bytes: Arc<[u8]>,
    pub version: String,
}

type Key = ([u8; 32], ArtworkSize);

pub(crate) struct Renditions {
    kept: Mutex<VecDeque<(Key, SizedArtwork)>>,
    workers: Arc<Semaphore>,
}

impl Default for Renditions {
    fn default() -> Self {
        Self {
            kept: Mutex::default(),
            workers: Arc::new(Semaphore::new(WORKERS)),
        }
    }
}

impl Renditions {
    fn find(&self, key: &Key) -> Option<SizedArtwork> {
        let mut kept = self.kept.lock().ok()?;
        let position = kept.iter().position(|(known, _)| known == key)?;
        let entry = kept.remove(position)?;
        let found = entry.1.clone();
        kept.push_front(entry);
        Some(found)
    }

    fn keep(&self, key: Key, artwork: SizedArtwork) {
        let Ok(mut kept) = self.kept.lock() else {
            return;
        };
        kept.retain(|(known, _)| *known != key);
        kept.push_front((key, artwork));
        let mut total = 0;
        kept.retain(|(_, artwork)| {
            total += artwork.bytes.len();
            total <= CACHE_BYTES
        });
    }
}

impl Catalog {
    #[tracing::instrument(level = "debug", skip_all, err(Debug), fields(size = ?size))]
    pub async fn sized_artwork(
        &self,
        artwork: Artwork,
        size: Option<ArtworkSize>,
    ) -> Result<SizedArtwork> {
        let permit = self
            .renditions
            .workers
            .clone()
            .acquire_owned()
            .await
            .map_err(|_| Error::Internal("Artwork resizing stopped".into()))?;
        let renditions = self.renditions.clone();
        tokio::task::spawn_blocking(move || {
            let _permit = permit;
            let digest: [u8; 32] = Sha256::digest(&artwork.bytes).into();
            let original = |artwork: Artwork| SizedArtwork {
                content_type: artwork.content_type,
                bytes: artwork.bytes.into(),
                version: hex(&digest),
            };
            let Some(size) = size else {
                return original(artwork);
            };
            let key = (digest, size);
            if let Some(kept) = renditions.find(&key) {
                return kept;
            }
            let started = Instant::now();
            let Some((bytes, content_type)) = rendition::shrink(&artwork.bytes, size.edge()) else {
                return original(artwork);
            };
            tracing::debug!(
                source_bytes = artwork.bytes.len(),
                sent_bytes = bytes.len(),
                elapsed_us = started.elapsed().as_micros() as u64,
                "Artwork resized"
            );
            let sized = SizedArtwork {
                content_type,
                bytes: bytes.into(),
                version: format!("{}-{}", hex(&digest), size.edge()),
            };
            renditions.keep(key, sized.clone());
            sized
        })
        .await
        .map_err(|_| Error::Internal("Artwork resizing stopped".into()))
    }
}

fn hex(digest: &[u8; 32]) -> String {
    digest.iter().map(|byte| format!("{byte:02x}")).collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    use image::{DynamicImage, ImageFormat, Rgb, RgbImage, Rgba, RgbaImage};
    use std::io::Cursor;

    fn encoded(image: DynamicImage, format: ImageFormat) -> Vec<u8> {
        let mut bytes = Cursor::new(Vec::new());
        image.write_to(&mut bytes, format).unwrap();
        bytes.into_inner()
    }

    fn photo(width: u32, height: u32) -> DynamicImage {
        DynamicImage::ImageRgb8(RgbImage::from_fn(width, height, |x, y| {
            Rgb([(x * 7) as u8, (y * 5) as u8, (x ^ y) as u8])
        }))
    }

    #[test]
    fn a_large_cover_shrinks_to_the_asked_edge_and_keeps_its_shape() {
        let bytes = encoded(photo(1600, 800), ImageFormat::Jpeg);
        for size in [ArtworkSize::Small, ArtworkSize::Medium, ArtworkSize::Large] {
            let (sent, content_type) = rendition::shrink(&bytes, size.edge()).unwrap();
            let image = image::load_from_memory(&sent).unwrap();
            assert_eq!(content_type, "image/jpeg");
            assert_eq!(
                (image.width(), image.height()),
                (size.edge(), size.edge() / 2)
            );
            assert!(sent.len() < bytes.len());
        }
    }

    #[test]
    fn a_cover_that_already_fits_is_sent_as_it_is() {
        let bytes = encoded(photo(150, 150), ImageFormat::Png);
        assert!(rendition::shrink(&bytes, ArtworkSize::Small.edge()).is_none());
    }

    #[test]
    fn transparency_survives_resizing() {
        let image = RgbaImage::from_fn(700, 700, |x, _| {
            Rgba([200, 20, 20, if x < 350 { 0 } else { 255 }])
        });
        let bytes = encoded(DynamicImage::ImageRgba8(image), ImageFormat::Png);
        let (sent, content_type) = rendition::shrink(&bytes, 192).unwrap();
        let image = image::load_from_memory(&sent).unwrap().into_rgba8();
        assert_eq!(content_type, "image/png");
        assert_eq!(image.get_pixel(10, 96).0[3], 0);
        assert_eq!(image.get_pixel(180, 96).0, [200, 20, 20, 255]);
    }

    #[test]
    fn an_unreadable_or_oversized_cover_is_left_alone() {
        assert!(rendition::shrink(b"\xff\xd8\xffnot really", 192).is_none());
        assert!(rendition::shrink(b"GIF89a", 192).is_none());
        let wide = encoded(photo(9000, 2), ImageFormat::Png);
        assert!(rendition::shrink(&wide, 192).is_none());
    }

    #[test]
    fn the_kept_covers_stay_within_their_budget_and_drop_the_oldest() {
        let renditions = Renditions::default();
        let artwork = |marker: u8| SizedArtwork {
            content_type: "image/jpeg",
            bytes: vec![marker; CACHE_BYTES / 3].into(),
            version: String::new(),
        };
        let key = |marker: u8| ([marker; 32], ArtworkSize::Small);
        for marker in 1..=3 {
            renditions.keep(key(marker), artwork(marker));
        }
        assert!(renditions.find(&key(1)).is_some());
        renditions.keep(key(4), artwork(4));
        assert!(renditions.find(&key(1)).is_some());
        assert!(renditions.find(&key(2)).is_none());
        assert!(renditions.find(&([1; 32], ArtworkSize::Medium)).is_none());
    }
}
