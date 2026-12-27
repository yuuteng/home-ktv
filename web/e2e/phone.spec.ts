import { expect, test, type APIRequestContext, type Page } from "@playwright/test";

const shot = (page: Page, name: string) => page.screenshot({ path: `e2e/shots/${name}.png` });

/** Empties the queue and stops whatever is playing so each test starts from an idle TV. */
async function reset(request: APIRequestContext) {
  await request.post("/api/queue/clear");
  for (let i = 0; i < 5; i++) {
    const state = await (await request.get("/api/state")).json();
    if (!state.now) break;
    await request.post("/api/player/skip");
  }
  await request.post("/api/player/volume", { data: { value: 100 } });
}

const queueTitles = (page: Page) => page.locator(".q-row .song-title").allTextContents();

test.beforeEach(async ({ request }) => reset(request));

test("search, queue, reorder and remote control", async ({ page }) => {
  await page.goto("/");
  await expect(page.getByRole("heading", { name: "HOME KTV" })).toBeVisible();
  await expect(page.locator(".card")).toHaveCount(12); // eleven charts plus favourites
  await shot(page, "1-home");

  // Search appends the selected keyword.
  await page.getByLabel("搜索歌曲").fill("晴天 周杰伦");
  await page.getByLabel("搜索歌曲").press("Enter");
  await expect(page.locator(".hint").first()).toHaveText("实际搜索：晴天 周杰伦 伴奏");
  await expect(page.locator(".song-row").nth(4)).toBeVisible();
  await shot(page, "2-results");

  // First song starts; three more wait, the last one added with "顶歌".
  const rows = page.locator(".song-row");
  const titles = await page.locator(".song-row .song-title").allTextContents();
  await rows.nth(0).getByRole("button", { name: "点歌" }).click();
  await expect(page.locator(".nowbar")).toBeVisible();
  await rows.nth(1).getByRole("button", { name: "点歌" }).click();
  await rows.nth(2).getByRole("button", { name: "点歌" }).click();
  await rows.nth(3).getByRole("button", { name: /顶歌/ }).click();
  await expect(rows.nth(0).locator(".queued-mark")).toHaveText("已点");
  await expect(page.locator(".tab .count")).toHaveText("3");
  await shot(page, "3-results-queued");

  // Queue tab: the "顶歌" song is first.
  await page.getByRole("button", { name: /已点/ }).last().click();
  await expect(page.locator(".now-card .now-title")).toHaveText(titles[0]);
  await expect.poll(() => queueTitles(page)).toEqual([titles[3], titles[1], titles[2]]);
  // Against the real TV app this waits for an actual download.
  await expect(page.locator(".now-card .eyebrow")).toContainText("正在唱", { timeout: 60_000 });
  await shot(page, "4-queue");

  // Move the last song to the top with its button.
  await page.locator(".q-row").nth(2).getByRole("button", { name: /顶歌/ }).click();
  await expect.poll(() => queueTitles(page)).toEqual([titles[2], titles[3], titles[1]]);

  // Drag the first row down one place.
  const grip = page.locator(".q-row").nth(0).locator(".grip");
  const box = (await grip.boundingBox())!;
  await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
  await page.mouse.down();
  await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2 + 40, { steps: 4 });
  await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2 + 66, { steps: 4 });
  await shot(page, "5-dragging");
  await page.mouse.up();
  await expect.poll(() => queueTitles(page)).toEqual([titles[3], titles[2], titles[1]]);

  // Delete one, then shuffle keeps the same songs.
  await page.locator(".q-row").nth(2).getByRole("button", { name: "删除" }).click();
  await expect(page.locator(".q-row")).toHaveCount(2);
  await page.getByRole("button", { name: "打乱" }).click();
  expect((await queueTitles(page)).sort()).toEqual([titles[2], titles[3]].sort());

  // Remote tab.
  await page.getByRole("button", { name: "遥控" }).click();
  await page.getByRole("button", { name: "暂停" }).click();
  await expect(page.getByRole("button", { name: "继续" })).toBeVisible();
  await page.getByRole("button", { name: "继续" }).click();
  await page.getByRole("button", { name: "升调" }).click();
  await page.getByRole("button", { name: "升调" }).click();
  await expect(page.locator(".step-number")).toHaveText("+2");
  await page.getByRole("button", { name: "音量减" }).click();
  await expect(page.locator(".volume-number")).toHaveText("90");
  await shot(page, "6-remote");

  // Skipping moves to the next song and the key goes back to the original.
  const before = await page.locator(".remote-now .now-title").textContent();
  await page.getByRole("button", { name: "切歌" }).click();
  await expect(page.locator(".remote-now .now-title")).not.toHaveText(before!);
  await expect(page.locator(".step-number")).toHaveText("0");
});

test("charts lead to a search", async ({ page }) => {
  await page.goto("/");
  await page.getByRole("button", { name: /^经典 50 首/ }).click();
  await expect(page.locator(".rank-row")).toHaveCount(50);
  await shot(page, "7-chart");
  await page.locator(".rank-row").first().click();
  await expect(page.locator(".hint").first()).toContainText("实际搜索：朋友 周华健 伴奏");
  await expect(page.locator(".song-row").first()).toBeVisible();

  // The browser's back button returns through the views instead of leaving the page.
  await page.goBack();
  await expect(page.locator(".rank-row")).toHaveCount(50);
  await page.goBack();
  await expect(page.getByRole("heading", { name: "HOME KTV" })).toBeVisible();

  await page.getByRole("button", { name: /港台歌手/ }).click();
  await expect(page.locator(".artist").first()).toBeVisible();
  await shot(page, "8-artists");
});

test("live chart shows fifty ranked songs", async ({ page }) => {
  await page.goto("/");
  await page.getByRole("button", { name: /内地热门 50/ }).click();
  await expect(page.locator(".rank-row")).toHaveCount(50, { timeout: 20_000 });
  await shot(page, "9-chart-live");
});

test("nickname is prefilled, can be randomised and saved", async ({ page }) => {
  await page.goto("/");
  const first = await page.locator(".nick").textContent();
  expect(first!.length).toBeGreaterThan(1);
  await page.locator(".nick").click();
  await expect(page.getByRole("dialog")).toBeVisible();
  await expect(page.getByLabel("昵称", { exact: true })).toHaveValue(first!);
  await shot(page, "10-nickname");
  await page.getByLabel("昵称", { exact: true }).fill("老王");
  await page.getByRole("button", { name: "保存" }).click();
  await expect(page.locator(".nick")).toHaveText("老王");
  await page.reload();
  await expect(page.locator(".nick")).toHaveText("老王");

  await page.locator(".nick").click();
  await page.getByRole("button", { name: "随机" }).click();
  await expect(page.getByLabel("昵称", { exact: true })).not.toHaveValue("老王");
});

test("favourites and a second phone staying in sync", async ({ page, browser }) => {
  await page.goto("/");
  await page.getByLabel("搜索歌曲").fill("后来 刘若英");
  await page.getByLabel("搜索歌曲").press("Enter");
  await page.locator(".song-row .song-main").first().click();
  await expect(page.getByRole("dialog")).toBeVisible();
  await shot(page, "11-song-sheet");
  await page.getByRole("button", { name: "收藏", exact: true }).click();
  await expect(page.getByRole("button", { name: "取消收藏" })).toBeVisible();
  await page.getByRole("dialog").getByRole("button", { name: "点歌", exact: true }).click();

  const other = await (await browser.newContext({ viewport: { width: 390, height: 844 } })).newPage();
  await other.goto((process.env.KTV_URL ?? "http://localhost:8099") + "/");
  await expect(other.locator(".nowbar")).toBeVisible();
  // The second phone is told when someone else adds a song; the phone that added it is not.
  await page.locator(".song-row").nth(1).getByRole("button", { name: "点歌" }).click();
  await expect(other.locator(".toast")).toContainText("点了");
  await expect(page.locator(".toast")).toHaveCount(0);
  await other.getByRole("button", { name: "切歌" }).click();
  await other.getByRole("button", { name: "切歌" }).click();
  await expect(page.locator(".nowbar")).toHaveCount(0);

  await page.goBack();
  await expect(page.getByRole("button", { name: /我的收藏/ })).toContainText("1 首");
  await page.getByRole("button", { name: /我的收藏/ }).click();
  await expect(page.locator(".song-row")).toHaveCount(1);
});
