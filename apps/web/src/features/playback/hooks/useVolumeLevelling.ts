import { useEffect } from "react";

import { levelsVolume, subscribeLevelling } from "../levelling";
import type { Player } from "../model";

export function useVolumeLevelling(player: Player) {
  useEffect(() => {
    const apply = () => player.levelVolume(levelsVolume());
    apply();
    return subscribeLevelling(apply);
  }, [player]);
}
