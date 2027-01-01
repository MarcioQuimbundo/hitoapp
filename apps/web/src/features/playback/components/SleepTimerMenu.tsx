import { useSyncExternalStore } from "react";
import { Moon } from "lucide-react";
import ActionMenu, { type ActionMenuItem } from "../../../shared/ui/ActionMenu";
import { SLEEP_MINUTES, type SleepTimer } from "../sleepTimer";
import { useSleepTimer } from "./SleepTimerProvider";

function turnOffLabel(timer: SleepTimer) {
  const minutes = timer.minutesLeft();
  return minutes === null
    ? "Turn off · stops after this track"
    : `Turn off · ${minutes} min left`;
}

function TimerMenu({ timer }: { timer: SleepTimer }) {
  const choice = useSyncExternalStore(timer.subscribe, timer.snapshot);
  const items = (): ActionMenuItem[] => [
    ...(choice
      ? [
          {
            id: "off",
            label: turnOffLabel(timer),
            onSelect: () => timer.cancel(),
          },
        ]
      : []),
    ...SLEEP_MINUTES.map((minutes) => ({
      label: `${minutes} minutes`,
      onSelect: () => timer.start({ minutes }),
    })),
    { label: "End of this track", onSelect: () => timer.start("track") },
  ];
  return (
    <span className="sleep-timer" data-on={choice ? "" : undefined}>
      <ActionMenu
        label={choice ? "Sleep timer, on" : "Sleep timer"}
        items={items}
        triggerClassName="icon-button"
        icon={
          <Moon
            size={18}
            fill={choice ? "currentColor" : "none"}
            aria-hidden="true"
          />
        }
        align="end"
      />
    </span>
  );
}

export default function SleepTimerMenu() {
  const timer = useSleepTimer();
  return timer && <TimerMenu timer={timer} />;
}
