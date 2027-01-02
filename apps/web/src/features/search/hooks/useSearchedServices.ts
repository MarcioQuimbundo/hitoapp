import type { Schema } from "../../../shared/schema";
import { useState } from "react";

const offers = (
  connection: Schema<"PluginInstallation">,
  capability: "search" | "sources",
) => connection.manifest.capabilities.includes(capability);

export function useSearchedServices(
  account: string,
  connections: Schema<"PluginInstallation">[],
  automatic: boolean,
) {
  const [choice, setChoice] = useState<{
    account: string;
    on: Readonly<Record<string, boolean>>;
  }>({ account, on: {} });
  const chosen = choice.account === account ? choice.on : {};
  const searchable = connections.filter((item) => offers(item, "search"));
  const services = [
    ...searchable.filter((item) => offers(item, "sources")),
    ...searchable.filter((item) => !offers(item, "sources")),
  ];
  return {
    services,
    isOn: (id: string) => chosen[id] ?? automatic,
    set: (ids: string[], on: boolean) =>
      setChoice({
        account,
        on: { ...chosen, ...Object.fromEntries(ids.map((id) => [id, on])) },
      }),
  };
}
