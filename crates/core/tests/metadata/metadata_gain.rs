use hito_core::Search;
use hito_core::test_support::support;

#[path = "../fixtures/id3_tags.rs"]
mod id3;

use id3::{Frame, Version, tag, text_payload, write_mp3_with_tag};

async fn stated_gain(name: &'static str, comments: &[(&str, &str)]) -> Option<f64> {
    let (dir, hito, actor, library, music) = support::library("gain-tag-host").await;
    let mut frames = vec![Frame::text("TIT2", name)];
    frames.extend(
        comments
            .iter()
            .map(|(key, value)| Frame::plain("TXXX", text_payload(&format!("{key}\0{value}")))),
    );
    write_mp3_with_tag(
        dir.path(),
        &music.join("tagged.mp3"),
        &tag(Version::V24, false, &frames),
    );
    support::scan(&hito, &actor, &library).await;
    let recording = hito
        .catalog
        .recordings(&actor, Search::default())
        .await
        .unwrap()
        .items
        .remove(0);
    let source = hito
        .catalog
        .sources(&actor, &recording.id)
        .await
        .unwrap()
        .remove(0);
    let granted = hito
        .playback
        .playback_source(&actor, &recording.id, &source.id)
        .await
        .unwrap();
    assert_eq!(granted.gain_db(), source.gain_db, "{name}");
    source.gain_db
}

#[tokio::test]
async fn a_source_states_the_gain_its_file_was_tagged_with() {
    assert_eq!(
        stated_gain("replay gain", &[("REPLAYGAIN_TRACK_GAIN", "-7.25 dB")]).await,
        Some(-7.25)
    );
    assert_eq!(
        stated_gain("whole number", &[("replaygain_track_gain", "-8 dB")]).await,
        Some(-8.0)
    );
    assert_eq!(
        stated_gain("r128", &[("R128_TRACK_GAIN", "-3072")]).await,
        Some(-7.0)
    );
}

#[tokio::test]
async fn a_source_without_a_usable_gain_states_none() {
    assert_eq!(stated_gain("untagged", &[]).await, None);
    assert_eq!(
        stated_gain("unreadable", &[("REPLAYGAIN_TRACK_GAIN", "very loud")]).await,
        None
    );
}
