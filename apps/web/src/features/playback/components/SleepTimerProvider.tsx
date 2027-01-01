import {
  createContext,
  useContext,
  useEffect,
  useState,
  type ReactNode,
} from "react";
import { SleepTimer } from "../sleepTimer";
import { usePlayer } from "./PlaybackProvider";

const SleepTimerContext = createContext<SleepTimer | null>(null);

export function SleepTimerProvider({ children }: { children: ReactNode }) {
  const player = usePlayer();
  const [timer] = useState(() => new SleepTimer(player));
  useEffect(() => () => timer.close(), [timer]);
  return (
    <SleepTimerContext.Provider value={timer}>
      {children}
    </SleepTimerContext.Provider>
  );
}

export function useSleepTimer() {
  return useContext(SleepTimerContext);
}
