"use client";

import { useEffect, useId, useMemo, useRef, useState, type KeyboardEvent } from "react";
import { adminGet, type AdminCategory, type AdminProductPage } from "../../lib/admin-client";
import { MAX_TARGETS, addTarget, matchesQuery, removeTarget, type PromotionScope, type PromotionTarget } from "../../lib/promotions";

type Kind = Exclude<PromotionScope, "ALL">;
type Option = PromotionTarget & { hint?: string };
type Brand = { id: number; slug: string; name: string };

const copy: Record<Kind, { label: string; placeholder: string; empty: string; noun: string }> = {
  CATEGORY: { label: "Kategoriler", placeholder: "Kategori adı yazın", empty: "Eşleşen kategori yok.", noun: "kategori" },
  BRAND: { label: "Markalar", placeholder: "Marka adı yazın", empty: "Eşleşen marka yok.", noun: "marka" },
  PRODUCT: { label: "Ürünler", placeholder: "Ürün adı, SKU veya barkod yazın", empty: "Eşleşen ürün yok.", noun: "ürün" },
};
const RESULT_LIMIT = 10;
const DEBOUNCE_MS = 250;

/**
 * Searchable multi-select for promotion targets (categories, brands, products). Categories come from one
 * list that is filtered locally; brands and products use the admin catalog search endpoints. The chosen
 * targets are chips with a remove button; the server still validates every slug.
 *
 * Keyboard: type to search, ArrowUp/ArrowDown to move, Enter to add, Escape to close, Backspace in the empty
 * field removes the last chip. The chips are a normal list of buttons, reachable with Tab.
 */
export function PromotionTargetPicker({ kind, targets, onChange, disabled = false }: {
  kind: Kind;
  targets: PromotionTarget[];
  onChange: (targets: PromotionTarget[]) => void;
  disabled?: boolean;
}) {
  const ids = useId();
  const inputId = `${ids}-input`;
  const listId = `${ids}-list`;
  const hintId = `${ids}-hint`;
  const text = copy[kind];
  const inputRef = useRef<HTMLInputElement>(null);
  const [query, setQuery] = useState("");
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(0);
  const [results, setResults] = useState<Option[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [categories, setCategories] = useState<AdminCategory[] | null>(null);
  const [names, setNames] = useState<Record<string, string>>({});

  const full = targets.length >= MAX_TARGETS;
  const chosen = useMemo(() => new Set(targets.map((target) => target.slug)), [targets]);

  // A different kind starts from a clean search box.
  useEffect(() => { setQuery(""); setResults([]); setOpen(false); setError(""); setNames({}); }, [kind]);

  // Categories: one request, filtered locally (the list is small and has no search endpoint).
  useEffect(() => {
    if (kind !== "CATEGORY" || categories) return;
    const controller = new AbortController();
    adminGet<AdminCategory[]>("catalog/categories", controller.signal)
      .then((rows) => { if (!controller.signal.aborted) setCategories(rows); })
      .catch((reason) => { if (!controller.signal.aborted) setError(reason instanceof Error ? reason.message : "Kategoriler yüklenemedi."); });
    return () => controller.abort();
  }, [kind, categories]);

  // Brands and products: debounced server search.
  useEffect(() => {
    if (kind === "CATEGORY" || !open) return;
    const controller = new AbortController();
    const term = query.trim();
    setLoading(true);
    const timer = window.setTimeout(() => {
      const request = kind === "BRAND"
        ? adminGet<Brand[]>(`catalog/brands?q=${encodeURIComponent(term)}&limit=${RESULT_LIMIT}`, controller.signal)
          .then((rows) => rows.map((row): Option => ({ slug: row.slug, name: row.name })))
        : term.length === 0
          ? Promise.resolve<Option[]>([])
          : adminGet<AdminProductPage>(`catalog/products/search?q=${encodeURIComponent(term)}&size=${RESULT_LIMIT}`, controller.signal)
            .then((page) => page.items.map((row): Option => ({ slug: row.slug, name: row.name, hint: row.slug })));
      request
        .then((rows) => { if (!controller.signal.aborted) { setResults(rows); setError(""); setActive(0); } })
        .catch((reason) => { if (!controller.signal.aborted) { setResults([]); setError(reason instanceof Error ? reason.message : "Arama yapılamadı."); } })
        .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    }, term === "" ? 0 : DEBOUNCE_MS);
    return () => { controller.abort(); window.clearTimeout(timer); };
  }, [kind, query, open]);

  // Chips loaded from an existing rule only know their slug: look the readable names up once.
  useEffect(() => {
    const missing = targets.filter((target) => target.name === target.slug && !names[target.slug]);
    if (missing.length === 0) return;
    if (kind === "CATEGORY") {
      if (!categories) return;
      const found = categories.filter((row) => missing.some((target) => target.slug === row.slug));
      // A slug that is no longer in the active list keeps showing as a slug; do not loop on it.
      if (found.length > 0) setNames((current) => ({ ...current, ...Object.fromEntries(found.map((row) => [row.slug, row.name])) }));
      return;
    }
    const controller = new AbortController();
    for (const target of missing.slice(0, 10)) {
      const url = kind === "BRAND"
        ? `catalog/brands?q=${encodeURIComponent(target.slug)}&limit=5`
        : `catalog/products/search?q=${encodeURIComponent(target.slug)}&size=5`;
      adminGet<Brand[] | AdminProductPage>(url, controller.signal)
        .then((payload) => {
          const rows = Array.isArray(payload) ? payload : payload.items;
          const found = rows.find((row) => row.slug === target.slug);
          if (found && !controller.signal.aborted) setNames((current) => ({ ...current, [target.slug]: found.name }));
        })
        .catch(() => { /* the slug stays visible, which is still correct */ });
    }
    return () => controller.abort();
  }, [kind, targets, categories, names]);

  const options: Option[] = useMemo(() => {
    const base: Option[] = kind === "CATEGORY"
      ? (categories ?? []).filter((row) => query.trim() === "" || matchesQuery(row.name, query) || matchesQuery(row.slug, query))
        .slice(0, RESULT_LIMIT).map((row) => ({ slug: row.slug, name: row.name }))
      : results;
    return base.filter((option) => !chosen.has(option.slug));
  }, [kind, categories, query, results, chosen]);

  useEffect(() => { setActive((index) => Math.min(index, Math.max(options.length - 1, 0))); }, [options.length]);

  function pick(option: Option) {
    onChange(addTarget(targets, { slug: option.slug, name: option.name }));
    setNames((current) => ({ ...current, [option.slug]: option.name }));
    setQuery("");
    setActive(0);
    inputRef.current?.focus();
  }

  function remove(slug: string) {
    onChange(removeTarget(targets, slug));
    inputRef.current?.focus();
  }

  function onKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === "ArrowDown") {
      event.preventDefault();
      if (!open) setOpen(true);
      else if (options.length > 0) setActive((index) => (index + 1) % options.length);
    } else if (event.key === "ArrowUp") {
      event.preventDefault();
      if (options.length > 0) setActive((index) => (index - 1 + options.length) % options.length);
    } else if (event.key === "Enter") {
      // Never submit the form from the search box; Enter only picks the highlighted result.
      event.preventDefault();
      if (open && options[active] && !full) pick(options[active]);
    } else if (event.key === "Escape") {
      if (open) { event.preventDefault(); event.stopPropagation(); setOpen(false); }
    } else if (event.key === "Backspace" && query === "" && targets.length > 0) {
      onChange(targets.slice(0, -1));
    }
  }

  const showList = open && !full;
  const status = loading ? "Aranıyor…" : error ? error : options.length === 0 && (kind !== "PRODUCT" || query.trim() !== "") ? text.empty : "";
  const activeId = showList && options[active] ? `${listId}-${active}` : undefined;
  const count = options.length === 0 ? status : `${options.length} sonuç`;

  return (
    <div className="target-picker" data-kind={kind}>
      <label htmlFor={inputId} className="target-picker__label">{text.label}</label>
      {targets.length > 0 && (
        <ul className="target-picker__chips" aria-label={`Seçilen ${text.noun} hedefleri`}>
          {targets.map((target) => {
            const label = names[target.slug] ?? target.name;
            return (
              <li key={target.slug} className="target-picker__chip">
                <span className="target-picker__chip-text">{label}{label !== target.slug && <small>{target.slug}</small>}</span>
                <button type="button" className="target-picker__remove" disabled={disabled} aria-label={`${label} hedefini kaldır`} onClick={() => remove(target.slug)}>
                  <span aria-hidden="true">×</span>
                </button>
              </li>
            );
          })}
        </ul>
      )}
      <div className="target-picker__box">
        <input
          ref={inputRef}
          id={inputId}
          type="text"
          role="combobox"
          autoComplete="off"
          aria-expanded={showList}
          aria-controls={listId}
          aria-autocomplete="list"
          aria-activedescendant={activeId}
          aria-describedby={hintId}
          placeholder={full ? `En fazla ${MAX_TARGETS} hedef seçilebilir` : text.placeholder}
          disabled={disabled || full}
          value={query}
          onChange={(event) => { setQuery(event.target.value); setOpen(true); }}
          onFocus={() => setOpen(true)}
          onClick={() => setOpen(true)}
          onBlur={(event) => {
            // Keep the list while a result is being clicked; close when focus leaves the picker.
            if (!event.currentTarget.closest(".target-picker")?.contains(event.relatedTarget as Node | null)) setOpen(false);
          }}
          onKeyDown={onKeyDown}
        />
        <ul id={listId} role="listbox" aria-label={`${text.label} sonuçları`} className="target-picker__list" hidden={!showList || options.length === 0}>
          {showList && options.map((option, index) => (
            <li
              key={option.slug}
              id={`${listId}-${index}`}
              role="option"
              aria-selected={index === active}
              className={index === active ? "target-picker__option is-active" : "target-picker__option"}
              onMouseDown={(event) => event.preventDefault()}
              onClick={() => pick(option)}
              onMouseEnter={() => setActive(index)}
            >
              <span>{option.name}</span>
              {option.hint && <small>{option.hint}</small>}
            </li>
          ))}
        </ul>
        {showList && options.length === 0 && status && <div className="target-picker__status">{status}</div>}
      </div>
      <small id={hintId} className="target-picker__hint">
        {targets.length}/{MAX_TARGETS} seçildi. Yazın, oklarla seçin, Enter ile ekleyin.
        {kind === "CATEGORY" && " Üst kategori seçilirse alt kategorilerindeki ürünleri de kapsar."}
      </small>
      <span className="h29-visually-hidden" role="status" aria-live="polite">{showList ? count : ""}</span>
    </div>
  );
}
