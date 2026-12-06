// Which failed calls count toward the 5 billed give-backs a month (index.ts's billed()). No network, no model:
//   deno test --allow-env index_test.ts
// Not deployed (only index.ts, entitlement.ts and plans.ts are).

import Anthropic from "npm:@anthropic-ai/sdk@1.8.0";

// index.ts starts serving when it is imported; take that call away first, so only its functions load.
(Deno as unknown as { serve: unknown }).serve = () => undefined;
const { billed } = await import("./index.ts");

function assertEquals(actual: unknown, expected: unknown, label: string) {
  if (actual !== expected) throw new Error(`${label}: expected ${expected}, got ${actual}`);
}

Deno.test("an error status from Anthropic was not billed: the use goes back without counting", () => {
  for (const status of [400, 401, 402, 403, 404, 408, 409, 413, 422, 429, 500, 503, 529]) {
    const error = Anthropic.APIError.generate(status, { type: "error", error: { type: "x", message: "x" } }, "x", new Headers());
    assertEquals(error instanceof Anthropic.APIError, true, `${status} is an APIError`);
    assertEquals(billed(error), false, `status ${status}`);
  }
});

Deno.test("anything else may have been billed: it counts toward the 5", () => {
  const cases: [string, unknown][] = [
    ["connection error (may come after the work was done)", new Anthropic.APIConnectionError({ message: "reset" })],
    ["timeout", new Anthropic.APIConnectionTimeoutError()],
    ["unreadable JSON answer", new SyntaxError("Unexpected end of JSON input")],
    ["a shape error after an answer", new TypeError("x")],
    ["anything thrown that is not an Error", "x"],
  ];
  for (const [label, error] of cases) assertEquals(billed(error), true, label);
});
