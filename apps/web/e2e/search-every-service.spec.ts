import { expect, test, type Page } from "@playwright/test";
import { openSharedAdminSession } from "./fixtures/admin-session";
import {
  ARTIST,
  connectSearchableServices,
  LIKED,
  OWNED,
} from "./fixtures/searchable-services";

const titles = (page: Page, section: string) =>
  page
    .getByRole("region", { name: section, exact: true })
    .getByRole("heading", { level: 3 });

test("typing searches every connected service, leads with your tracks and never repeats a song", async ({
  page,
  baseURL,
}) => {
  await openSharedAdminSession(page);
  const services = await connectSearchableServices(page, baseURL!);
  try {
    await page.emulateMedia({ colorScheme: "dark" });
    await page.goto("/search");
    await page
      .getByRole("searchbox", { name: "Search", exact: true })
      .pressSequentially(ARTIST);
    await expect(titles(page, "From Harbour Music")).toHaveText(["Stone Pier"]);
    await expect(titles(page, "From Lantern Video")).toHaveText([
      "Morning Ferry (Official Audio)",
      "Morning Ferry (Live)",
      "Night Crossing",
    ]);
    expect(services.music.queries).toContain(ARTIST);
    expect(services.video.queries).toContain(ARTIST);
    const library = await (
      await page.request.get(
        `/api/v1/recordings?q=${encodeURIComponent(ARTIST)}`,
      )
    ).json();
    const found = library.items.map((item: { title: string }) => item.title);
    expect(found[0]).toBe(LIKED);
    expect([...found].sort()).toEqual([...OWNED].sort());

    await page
      .getByRole("button", { name: "Lantern Video", exact: true })
      .click();
    await expect(
      page.getByRole("region", { name: "From Lantern Video", exact: true }),
    ).toHaveCount(0);
    await expect(titles(page, "From Harbour Music")).toHaveText([
      "Morning Ferry",
      "Stone Pier",
    ]);
  } finally {
    await services.close();
  }
});
