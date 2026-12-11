// Builds every kind from plans.ts at its largest and counts what it would send the model, so no request can come near
// the 100,000-token line (a CJK character is up to about 3 tokens). No network, no model, no SDK:
//   deno test Backend/supabase/functions/etftogo-ai/plans_test.ts
// Not deployed (only index.ts, entitlement.ts and plans.ts are).

import { BUDGET, clip, conversation, type Json, KINDS, LIMITS, line, type Plan, PLANS, sentChars } from "./plans.ts";

function assertEquals(actual: unknown, expected: unknown, label: string) {
  if (actual !== expected) throw new Error(`${label}: expected ${JSON.stringify(expected)}, got ${JSON.stringify(actual)}`);
}
function assert(condition: boolean, label: string) {
  if (!condition) throw new Error(label);
}
function planOf(kind: keyof typeof PLANS, input: Json): Plan {
  const plan = PLANS[kind](input);
  if (!plan) throw new Error(`${kind}: refused an input it should take`);
  return plan;
}

/** A JSON object whose JSON.stringify is exactly `length` characters. */
function objectOfLength(length: number): Json {
  const shell = JSON.stringify({ x: "" }).length;
  return { x: "字".repeat(length - shell) };
}

// Worst cases: characters JSON spells longest once inside <data> (a quote is two), far too much of everything.
const QUOTES = '"'.repeat(5_000);
const HUGE = "說".repeat(200_000);

/** Every kind at its largest. Each must take the input (cut, not refused) and stay within its budget. */
function largest(): Record<keyof typeof PLANS, Json> {
  // 41 turns, so the last is a question (a conversation ending with an answer is refused).
  const turns = Array.from({ length: 41 }, (_, i) => ({ role: i % 2 === 0 ? "user" : "assistant", content: HUGE }));
  return {
    ask: { messages: turns, pocket: objectOfLength(LIMITS.askPocket) },
    checkup: { facts: objectOfLength(LIMITS.checkupFacts) },
    explain_dividend: {
      code: "00679B",
      name: QUOTES,
      frequency: QUOTES,
      announcements: Array.from({ length: 50 }, () => ({ exDate: QUOTES, payDate: QUOTES, perShare: Number.MAX_VALUE })),
    },
    narrative: { period: QUOTES, card: objectOfLength(LIMITS.narrativeCard) },
    prospectus: { code: QUOTES, name: QUOTES, text: HUGE },
    pdf_holdings: { text: HUGE, source: "pdf" },
    voice_entry: {
      transcript: HUGE,
      today: "2026-12-06",
      funds: Array.from({ length: 500 }, () => ({ code: QUOTES, name: QUOTES + "\u0001".repeat(100) })),
    },
  };
}

Deno.test("every kind at its largest stays within its budget", () => {
  const inputs = largest();
  const sizes: string[] = [];
  for (const kind of KINDS) {
    const sent = sentChars(planOf(kind, inputs[kind]));
    sizes.push(`${kind} ${sent}/${BUDGET[kind]}`);
    assert(sent <= BUDGET[kind], `${kind} sends ${sent} characters, over ${BUDGET[kind]}`);
    // At 3 tokens a character, far from the 100,000-token line.
    assert(sent * 3 < 100_000, `${kind}: ${sent * 3} tokens at worst`);
  }
  console.log(sizes.join("\n"));
  assertEquals(BUDGET.prospectus, 28_000, "prospectus budget");
  assert(KINDS.every((k) => k === "prospectus" || BUDGET[k] === 12_000), "12,000 for the other kinds");
});

Deno.test("long text is cut to its limit, not refused", () => {
  const prospectus = planOf("prospectus", { code: "00878", name: "國泰永續高股息", text: HUGE });
  assert(prospectus.messages[0].content.includes("說".repeat(LIMITS.prospectusText) + "\n</data>"), "24,000 characters kept");
  assert(!prospectus.messages[0].content.includes("說".repeat(LIMITS.prospectusText + 1)), "and no more");
  const pdf = planOf("pdf_holdings", { text: HUGE, source: "pdf" });
  assertEquals(pdf.messages[0].content, `<data>\n${"說".repeat(LIMITS.pdfText)}\n</data>`, "pdf text");
  const voice = planOf("voice_entry", { transcript: HUGE, today: "2026-12-06", funds: [] });
  assert(voice.messages[0].content.endsWith(`「${"說".repeat(LIMITS.voiceTranscript)}」`), "transcript cut to 300");
  const fundsSent = (voice: Plan) => JSON.parse(voice.messages[0].content.split("\n")[1]).funds.length;
  const many = planOf("voice_entry", {
    transcript: "買一張",
    today: "2026-12-06",
    funds: Array.from({ length: 80 }, (_, i) => ({ code: String(1000 + i), name: "測試" })),
  });
  assertEquals(fundsSent(many), LIMITS.voiceFunds, "funds cut to 50");
});

Deno.test("a JSON object over its limit is refused, as before; at its limit it is taken", () => {
  const question = [{ role: "user", content: "我的怪獸哪一類最多？" }];
  assert(PLANS.ask({ messages: question, pocket: objectOfLength(LIMITS.askPocket) }) !== null, "pocket at its limit");
  assertEquals(PLANS.ask({ messages: question, pocket: objectOfLength(LIMITS.askPocket + 1) }), null, "pocket over");
  assert(PLANS.checkup({ facts: objectOfLength(LIMITS.checkupFacts) }) !== null, "facts at their limit");
  assertEquals(PLANS.checkup({ facts: objectOfLength(LIMITS.checkupFacts + 1) }), null, "facts over");
  assert(PLANS.narrative({ period: "2026 年 11 月", card: objectOfLength(LIMITS.narrativeCard) }) !== null, "card at its limit");
  assertEquals(PLANS.narrative({ period: "2026 年 11 月", card: objectOfLength(LIMITS.narrativeCard + 1) }), null, "card over");
});

Deno.test("the conversation keeps the last turns, each and all within their limits, starting with a question", () => {
  const turn = (role: string, content: string) => ({ role, content });
  // 13 short turns (0 is a question): the last 11 are 2…12, which start with a question.
  const short = Array.from({ length: 13 }, (_, i) => turn(i % 2 === 0 ? "user" : "assistant", String(i)));
  assertEquals(conversation(short)?.map((t) => t.content).join(","), "2,3,4,5,6,7,8,9,10,11,12", "last 11");
  // Two questions in a row (the first went unanswered): the last 11 start with an answer, which goes.
  const unanswered = [turn("user", "0"), turn("assistant", "1"), turn("user", "2")]
    .concat(Array.from({ length: 9 }, (_, i) => turn(i % 2 === 0 ? "user" : "assistant", String(i + 3))));
  assertEquals(conversation(unanswered)?.map((t) => t.content).join(","), "2,3,4,5,6,7,8,9,10,11", "no answer first");

  // Long turns: each cut, then the oldest dropped until all fit 6,000.
  const long = Array.from({ length: 11 }, (_, i) => turn(i % 2 === 0 ? "user" : "assistant", (i % 2 === 0 ? "問" : "答").repeat(5_000)));
  const kept = conversation(long)!;
  const total = kept.reduce((sum, t) => sum + t.content.length, 0);
  assert(total <= LIMITS.askConversation, `conversation ${total}`);
  assertEquals(kept[0].role, "user", "starts with a question");
  assertEquals(kept[kept.length - 1].content, "問".repeat(LIMITS.askQuestion), "the last question, cut to 500");
  assert(kept.every((t) => t.content.length <= (t.role === "user" ? LIMITS.askQuestion : LIMITS.askReply)), "each turn");
  // 6 × 500 + 5 × 1,200 = 9,000: the two oldest questions and answers go (5,600 left), a question leads.
  assertEquals(kept.length, 7, "turns kept");
  assertEquals(total, 4 * 500 + 3 * 1_200, "characters kept");

  // A conversation that ends with an answer, has no turns, or is not a list is refused.
  assertEquals(conversation([turn("user", "嗨"), turn("assistant", "你好")]), null, "ends with an answer");
  assertEquals(conversation([]), null, "empty");
  assertEquals(conversation("嗨"), null, "not a list");
  assertEquals(conversation([turn("user", "   ")]), null, "only blanks");
});

Deno.test("what the app sends at its own limits reaches the model whole", () => {
  // AskPocket.history's largest: 11 turns, questions of 500 and answers of 1,200, oldest dropped to fit 6,000.
  const turns = [
    { role: "user", content: "問".repeat(500) },
    { role: "assistant", content: "答".repeat(1_200) },
    { role: "user", content: "問".repeat(500) },
    { role: "assistant", content: "答".repeat(1_200) },
    { role: "user", content: "問".repeat(500) },
    { role: "assistant", content: "答".repeat(1_200) },
    { role: "user", content: "問".repeat(500) },
  ];
  const kept = conversation(turns)!;
  assertEquals(kept.length, turns.length, "nothing dropped");
  assertEquals(kept.map((t) => t.content).join(""), turns.map((t) => t.content).join(""), "nothing cut");
});

Deno.test("clip and line", () => {
  assertEquals(clip("  abc  ", 10), "abc", "trimmed");
  assertEquals(clip(42, 10), "", "not a string");
  assertEquals(clip("a😀b", 2), "a", "a pair the cut splits is dropped whole");
  assertEquals(clip("a😀b", 3), "a😀", "a whole pair is kept");
  assertEquals(clip("a\uDE00b\uD83D", 10), "ab", "lone halves are dropped");
  assertEquals(clip("第一行\n第二行", 10), "第一行\n第二行", "text keeps its lines");
  assertEquals(line("元大\u0000台灣\n50", 40), "元大台灣50", "a line has no control characters");
});

Deno.test("the shapes the model's answers are cut to", () => {
  const ask = planOf("ask", { messages: [{ role: "user", content: "嗨" }], pocket: {} });
  assertEquals(String(ask.shape("答".repeat(5_000)).reply).length, LIMITS.askReply, "an answer is never longer than the app sends back");
  assertEquals(ask.maxTokens, 3000, "ask max_tokens");
  const tokens = KINDS.map((k) => {
    const sample: Record<string, Json> = {
      ask: { messages: [{ role: "user", content: "嗨" }], pocket: {} },
      checkup: { facts: {} },
      explain_dividend: { code: "0056", announcements: [{ exDate: "2026-10-21", payDate: "2026-11-14", perShare: 1.07 }] },
      narrative: { period: "2026 年 11 月", card: {} },
      prospectus: { text: "說".repeat(60) },
      pdf_holdings: { text: "0050 1000" },
      voice_entry: { transcript: "買一張 0050", today: "2026-12-06" },
    };
    return `${k}=${planOf(k, sample[k]).maxTokens}`;
  });
  assertEquals(tokens.join(" "), "ask=3000 checkup=4000 explain_dividend=3000 narrative=3000 prospectus=8000 pdf_holdings=8000 voice_entry=2000", "max_tokens");
});
