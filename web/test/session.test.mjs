import { test } from "node:test";
import assert from "node:assert/strict";
import { sessionAction } from "../public/js/session.js";

// Same cases as app/src/test/.../SessionRuleTest.kt
test("a device without a session claims one", () => {
  assert.equal(sessionAction(null, null, false), "claim");
  assert.equal(sessionAction(null, "other", false), "claim");
  assert.equal(sessionAction("mine", null, false), "claim");
});
test("the active device stays signed in", () => assert.equal(sessionAction("mine", "mine", false), "ok"));
test("another sign-in signs this device out", () => assert.equal(sessionAction("mine", "other", false), "signOut"));
test("nothing happens while this device's claim is being saved", () => assert.equal(sessionAction("mine", "old", true), "ok"));
