import { test } from "node:test";
import assert from "node:assert/strict";
import {
  cleanSuggestions,
  comboboxReducer,
  initialComboboxState,
  normalizeQuery,
  searchHref,
  shouldSuggest,
} from "../../../packages/ui/src/search-combobox-state.ts";

const run = (state, ...actions) => actions.reduce(comboboxReducer, state);

test("suggestions start at two characters after trimming", () => {
  assert.equal(shouldSuggest(""), false);
  assert.equal(shouldSuggest(" a "), false);
  assert.equal(shouldSuggest("de"), true);
  assert.equal(shouldSuggest("  de  fter "), true);
  assert.equal(normalizeQuery("  defter   kalem "), "defter kalem");
});

test("results open the list and an empty result closes it", () => {
  const open = run(initialComboboxState, { type: "results", count: 3 });
  assert.deepEqual(open, { open: true, active: -1, count: 3 });
  assert.equal(run(open, { type: "results", count: 0 }).open, false);
});

test("arrow keys cycle through options and back to the text box", () => {
  let state = run(initialComboboxState, { type: "results", count: 2 });
  state = run(state, { type: "next" });
  assert.equal(state.active, 0);
  state = run(state, { type: "next" });
  assert.equal(state.active, 1);
  state = run(state, { type: "next" });
  assert.equal(state.active, -1);
  state = run(state, { type: "prev" });
  assert.equal(state.active, 1);
});

test("escape closes without losing results, focus reopens them", () => {
  let state = run(initialComboboxState, { type: "results", count: 2 }, { type: "next" }, { type: "close" });
  assert.equal(state.open, false);
  assert.equal(state.active, -1);
  state = run(state, { type: "reopen" });
  assert.equal(state.open, true);
  assert.equal(run(initialComboboxState, { type: "reopen" }).open, false);
});

test("arrow down reopens a closed list on the first option; hover is bounds-checked", () => {
  let state = run(initialComboboxState, { type: "results", count: 3 }, { type: "close" }, { type: "next" });
  assert.deepEqual(state, { open: true, active: 0, count: 3 });
  state = run(state, { type: "hover", index: 2 });
  assert.equal(state.active, 2);
  assert.equal(run(state, { type: "hover", index: 9 }).active, 2);
  assert.deepEqual(run(initialComboboxState, { type: "next" }), initialComboboxState);
});

test("untrusted suggestion payloads are cleaned", () => {
  assert.deepEqual(cleanSuggestions(["Defter", "defter", " Kalem ", 3, null, ""]), ["Defter", "Kalem"]);
  assert.deepEqual(cleanSuggestions({ not: "array" }), []);
  assert.equal(cleanSuggestions(Array.from({ length: 20 }, (_, i) => `s${i}`)).length, 6);
});

test("submitting a suggestion goes to /arama?q=", () => {
  assert.equal(searchHref("kalem seti"), "/arama?q=kalem%20seti");
  assert.equal(searchHref(" şeker & süt "), "/arama?q=%C5%9Feker%20%26%20s%C3%BCt");
});
