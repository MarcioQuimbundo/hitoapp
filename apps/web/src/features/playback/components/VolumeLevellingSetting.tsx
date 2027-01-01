import Switch from "../../../shared/ui/Switch";
import { setLevelsVolume, useLevelsVolume } from "../levelling";

export default function VolumeLevellingSetting() {
  return (
    <Switch
      id="level-volume"
      label="Level volume between songs"
      hint="Turns louder songs down using the volume tags in your files. Songs without a tag play as they are."
      checked={useLevelsVolume()}
      onChange={setLevelsVolume}
    />
  );
}
