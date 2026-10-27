"use client";

import { useEffect, useId, useReducer, useRef, useState, type KeyboardEvent } from "react";
import { SearchIcon } from "./icons";
import {
  SUGGEST_DEBOUNCE_MS,
  cleanSuggestions,
  comboboxReducer,
  initialComboboxState,
  searchHref,
  shouldSuggest,
  normalizeQuery,
} from "./search-combobox-state";

export type SearchSuggestFn = (query: string, signal: AbortSignal) => Promise<string[]>;

/**
 * Header search form with an ARIA 1.2 combobox/listbox. Without a `suggest` function it is the plain
 * GET form. Suggestion failures close the list silently; submitting always goes to /arama?q=.
 */
export function SearchBox({ suggest }: { suggest?: SearchSuggestFn }) {
  const uid = useId();
  const inputId = "h29-global-search";
  const listId = `${uid}-suggestions`;
  const optionId = (index: number) => `${uid}-option-${index}`;
  const [query, setQuery] = useState("");
  const [options, setOptions] = useState<string[]>([]);
  const [state, dispatch] = useReducer(comboboxReducer, initialComboboxState);
  const inputRef = useRef<HTMLInputElement>(null);
  const requestRef = useRef(0);

  useEffect(() => {
    if (!suggest) return;
    requestRef.current += 1;
    const ticket = requestRef.current;
    if (!shouldSuggest(query)) {
      setOptions([]);
      dispatch({ type: "results", count: 0 });
      return;
    }
    const controller = new AbortController();
    const timer = window.setTimeout(async () => {
      try {
        const found = cleanSuggestions(await suggest(normalizeQuery(query), controller.signal));
        if (controller.signal.aborted || ticket !== requestRef.current) return;
        setOptions(found);
        dispatch({ type: "results", count: found.length });
      } catch {
        if (controller.signal.aborted || ticket !== requestRef.current) return;
        setOptions([]);
        dispatch({ type: "results", count: 0 });
      }
    }, SUGGEST_DEBOUNCE_MS);
    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [query, suggest]);

  function go(text: string) {
    dispatch({ type: "close" });
    window.location.assign(searchHref(text));
  }

  function onKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === "ArrowDown") {
      event.preventDefault();
      dispatch({ type: "next" });
    } else if (event.key === "ArrowUp") {
      event.preventDefault();
      dispatch({ type: "prev" });
    } else if (event.key === "Escape") {
      if (state.open) {
        event.preventDefault();
        dispatch({ type: "close" });
      }
    } else if (event.key === "Enter" && state.open && state.active >= 0 && options[state.active]) {
      event.preventDefault();
      setQuery(options[state.active]);
      go(options[state.active]);
    }
  }

  const expanded = state.open && options.length > 0;

  return (
    <form className="h29-search" action="/arama" method="get" role="search">
      <label className="h29-visually-hidden" htmlFor={inputId}>Ürün, kategori veya marka ara</label>
      <input
        ref={inputRef}
        id={inputId}
        name="q"
        type="search"
        placeholder="Ürün, kategori veya marka ara"
        autoComplete="off"
        value={query}
        onChange={(event) => setQuery(event.target.value)}
        onKeyDown={suggest ? onKeyDown : undefined}
        onFocus={suggest ? () => dispatch({ type: "reopen" }) : undefined}
        onBlur={suggest ? () => dispatch({ type: "close" }) : undefined}
        {...(suggest
          ? {
              role: "combobox" as const,
              "aria-autocomplete": "list" as const,
              "aria-expanded": expanded,
              "aria-controls": listId,
              "aria-activedescendant": expanded && state.active >= 0 ? optionId(state.active) : undefined,
            }
          : {})}
      />
      <button type="submit" aria-label="Ara"><SearchIcon /></button>
      {suggest && (
        <>
          <ul
            id={listId}
            role="listbox"
            aria-label="Arama önerileri"
            className="h29-search__list"
            hidden={!expanded}
          >
            {expanded && options.map((option, index) => (
              <li
                key={option}
                id={optionId(index)}
                role="option"
                aria-selected={state.active === index}
                className="h29-search__option"
                data-active={state.active === index ? "true" : undefined}
                onMouseDown={(event) => event.preventDefault()}
                onMouseEnter={() => dispatch({ type: "hover", index })}
                onClick={() => {
                  setQuery(option);
                  go(option);
                }}
              >
                <SearchIcon />
                <span>{option}</span>
              </li>
            ))}
          </ul>
          <span className="h29-visually-hidden" role="status" aria-live="polite">
            {expanded ? `${options.length} öneri var. Gezinmek için yön tuşlarını kullanın.` : ""}
          </span>
        </>
      )}
    </form>
  );
}
