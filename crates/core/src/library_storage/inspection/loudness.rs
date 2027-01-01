const REPLAY_GAIN_ABOVE_R128_DB: f64 = 5.0;
const LARGEST_PLAUSIBLE_DB: f64 = 60.0;

pub(super) fn replay_gain(value: &str) -> Option<f64> {
    let value = value.trim();
    let number = match value
        .len()
        .checked_sub(2)
        .and_then(|at| value.split_at_checked(at))
    {
        Some((number, unit)) if unit.eq_ignore_ascii_case("db") => number,
        _ => value,
    };
    plausible(number.trim().parse().ok()?)
}

pub(super) fn r128_gain(value: &str) -> Option<f64> {
    let steps: i16 = value.trim().parse().ok()?;
    plausible(f64::from(steps) / 256.0 + REPLAY_GAIN_ABOVE_R128_DB)
}

fn plausible(gain: f64) -> Option<f64> {
    (gain.is_finite() && gain.abs() <= LARGEST_PLAUSIBLE_DB).then_some(gain)
}

#[cfg(test)]
mod tests {
    use super::{r128_gain, replay_gain};

    #[test]
    fn a_replay_gain_tag_is_read_with_or_without_its_unit() {
        assert_eq!(replay_gain("-7.25 dB"), Some(-7.25));
        assert_eq!(replay_gain(" +3.5DB "), Some(3.5));
        assert_eq!(replay_gain("-0.5"), Some(-0.5));
    }

    #[test]
    fn an_r128_tag_is_moved_to_the_replay_gain_reference() {
        assert_eq!(r128_gain("-3072"), Some(-7.0));
        assert_eq!(r128_gain("0"), Some(5.0));
    }

    #[test]
    fn a_tag_that_makes_no_sense_is_ignored() {
        for value in ["", "dB", "loud", "NaN dB", "inf", "-900 dB", "é"] {
            assert_eq!(replay_gain(value), None, "{value}");
        }
        for value in ["", "-7.25 dB", "99999"] {
            assert_eq!(r128_gain(value), None, "{value}");
        }
    }
}
