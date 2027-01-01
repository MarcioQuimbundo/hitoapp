mod pcm;
mod symphonia;

use crate::{Input, Result};
use ::symphonia::core::audio::Channels;
pub use pcm::PcmSource;
use std::time::Duration;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct AudioFormat {
    pub sample_rate: u32,
    pub channels: u16,
    pub duration: Option<Duration>,
}

pub struct Decoded<'a> {
    pub samples: &'a [f32],
    pub position: Duration,
}

pub struct Decoder {
    backend: Backend,
    level: Option<Level>,
    levelled: Vec<f32>,
}

type Level = Box<dyn Fn() -> f32 + Send>;

enum Backend {
    Symphonia(symphonia::Decoder),
    Pcm(pcm::Decoder),
}

impl Decoder {
    pub fn open(input: impl Input + 'static) -> Result<Self> {
        symphonia::Decoder::open(input).map(|decoder| Self {
            backend: Backend::Symphonia(decoder),
            level: None,
            levelled: Vec::new(),
        })
    }

    pub fn from_pcm(source: impl PcmSource + 'static) -> Result<Self> {
        pcm::Decoder::open(source).map(|decoder| Self {
            backend: Backend::Pcm(decoder),
            level: None,
            levelled: Vec::new(),
        })
    }

    pub fn with_level(self, level: impl Fn() -> f32 + Send + 'static) -> Self {
        Self {
            level: Some(Box::new(level)),
            ..self
        }
    }

    pub fn format(&self) -> AudioFormat {
        match &self.backend {
            Backend::Symphonia(decoder) => decoder.format(),
            Backend::Pcm(decoder) => decoder.format(),
        }
    }

    pub(crate) fn layout(&self) -> &Channels {
        match &self.backend {
            Backend::Symphonia(decoder) => decoder.layout(),
            Backend::Pcm(decoder) => decoder.layout(),
        }
    }

    pub fn read(&mut self) -> Result<Option<Decoded<'_>>> {
        self.read_until(|| false)
    }

    pub fn read_until(
        &mut self,
        mut interrupted: impl FnMut() -> bool,
    ) -> Result<Option<Decoded<'_>>> {
        let decoded = match &mut self.backend {
            Backend::Symphonia(decoder) => decoder.read_until(&mut interrupted),
            Backend::Pcm(decoder) => decoder.read(&mut interrupted),
        }?;
        let level = self.level.as_ref().map_or(1.0, |level| level());
        if level == 1.0 {
            return Ok(decoded);
        }
        Ok(decoded.map(|decoded| {
            self.levelled.clear();
            self.levelled
                .extend(decoded.samples.iter().map(|sample| sample * level));
            Decoded {
                samples: &self.levelled,
                position: decoded.position,
            }
        }))
    }

    pub fn seek(&mut self, position: Duration) -> Result<()> {
        match &mut self.backend {
            Backend::Symphonia(decoder) => decoder.seek(position),
            Backend::Pcm(decoder) => decoder.seek(position),
        }
    }
}
