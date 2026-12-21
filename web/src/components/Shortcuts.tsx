// Keyboard shortcuts: the app-wide layer (?, /, ⌘K, g + letter, 1–7, Esc),
// page keys (lists, card page, deck builder, binder), the bottom-right hint
// and the cheat sheet. The logic lives in lib/shortcuts.ts; the iOS and
// Android apps have their own key combos and the same catalog and filter
// (OnePieceTCG/OnePieceTCG/App/Shortcuts.swift + Views/ShortcutsSheet.swift,
// android/.../domain/Shortcuts.kt + ui/components/ShortcutsSheet.kt).
import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ReactNode,
  type RefObject,
} from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import {
  copyDelta,
  filterShortcutGroups,
  KEY_WORDS,
  matchShortcut,
  nextItemIndex,
  NO_SEQUENCE,
  pageForPath,
  platformOf,
  shortcutGroups,
  TAB_SHORTCUTS,
  type Direction,
  type SequenceState,
} from '../lib/shortcuts';
import { KEYS, load, save } from '../state/storage';

/** Handles a page key; returns true when it used it (the browser's default is then stopped). */
export type PageKeyHandler = (e: KeyboardEvent) => boolean;

interface Entry {
  handler: RefObject<PageKeyHandler>;
  /** Registered by an open modal (e.g. Test hand): the only handler that gets keys while it's open. */
  modal: boolean;
  /** Also gets keys with Ctrl / ⌘ / Alt held (e.g. ⌘Z in the deck builder); other handlers never do. */
  modifiers: boolean;
}

interface ShortcutPrefs {
  enabled: boolean;
  hint: boolean;
}
const DEFAULT_PREFS: ShortcutPrefs = { enabled: true, hint: true };

interface ShortcutsApi extends ShortcutPrefs {
  setEnabled: (on: boolean) => void;
  setHint: (on: boolean) => void;
  openSheet: () => void;
  register: (entry: Entry) => () => void;
}

const ShortcutsContext = createContext<ShortcutsApi | null>(null);

export function useShortcuts(): ShortcutsApi {
  const api = useContext(ShortcutsContext);
  if (!api) throw new Error('useShortcuts outside ShortcutsProvider');
  return api;
}

/** Text fields, selects and editable elements: single-key shortcuts stay off while one has focus. */
export function isTypingTarget(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) return false;
  if (target.isContentEditable) return true;
  if (target instanceof HTMLInputElement) {
    return !['checkbox', 'radio', 'button', 'submit', 'reset', 'range', 'color', 'file'].includes(target.type);
  }
  return target instanceof HTMLTextAreaElement || target instanceof HTMLSelectElement;
}

/** The visible search field of the page, if it has one. */
function pageSearch(): HTMLInputElement | null {
  const fields = Array.from(document.querySelectorAll<HTMLInputElement>('.main input[type="search"]'));
  return fields.find((el) => el.offsetParent !== null) ?? null;
}

const platform = platformOf(typeof navigator === 'undefined' ? '' : navigator.userAgent);

export function ShortcutsProvider({ children }: { children: ReactNode }) {
  const [prefs, setPrefs] = useState<ShortcutPrefs>(() => ({ ...DEFAULT_PREFS, ...load<Partial<ShortcutPrefs>>(KEYS.shortcuts, {}) }));
  const [open, setOpen] = useState(false);
  const stack = useRef<Entry[]>([]);
  const update = useCallback((change: Partial<ShortcutPrefs>) => {
    setPrefs((p) => {
      const next = { ...p, ...change };
      save(KEYS.shortcuts, next);
      return next;
    });
  }, []);
  const register = useCallback((entry: Entry) => {
    stack.current.push(entry);
    return () => {
      stack.current = stack.current.filter((e) => e !== entry);
    };
  }, []);
  const api = useMemo<ShortcutsApi>(
    () => ({
      ...prefs,
      setEnabled: (enabled) => update({ enabled }),
      setHint: (hint) => update({ hint }),
      openSheet: () => setOpen(true),
      register,
    }),
    [prefs, update, register],
  );
  return (
    <ShortcutsContext.Provider value={api}>
      {children}
      <ShortcutsLayer stack={stack} open={open} setOpen={setOpen} />
    </ShortcutsContext.Provider>
  );
}

/**
 * Lets a page (or an open modal, with `modal`) handle keys that aren't
 * app-wide shortcuts, newest handler first until one uses the key. Never while
 * typing in a field; page handlers never while a modal is open, and modal
 * handlers only then.
 */
export function usePageKeys(
  handler: PageKeyHandler,
  { modal = false, enabled = true, modifiers = false }: { modal?: boolean; enabled?: boolean; modifiers?: boolean } = {},
) {
  const api = useContext(ShortcutsContext);
  const ref = useRef(handler);
  ref.current = handler;
  const register = api?.register;
  useEffect(() => {
    if (!register || !enabled) return;
    return register({ handler: ref, modal, modifiers });
  }, [register, modal, enabled, modifiers]);
}

function ShortcutsLayer({ stack, open, setOpen }: { stack: RefObject<Entry[]>; open: boolean; setOpen: (open: boolean) => void }) {
  const api = useShortcuts();
  const navigate = useNavigate();
  const { pathname } = useLocation();
  const sequence = useRef<SequenceState>(NO_SEQUENCE);
  const searchAfterNavigate = useRef(false);
  // The listener is added once; it reads the latest values through these.
  const live = useRef({ open, enabled: api.enabled });
  live.current = { open, enabled: api.enabled };

  const focusSearch = useCallback(() => {
    const field = pageSearch();
    if (field) {
      field.focus();
      field.select();
    } else {
      searchAfterNavigate.current = true;
      navigate('/');
    }
  }, [navigate]);

  // "/" on a page without a search goes to Browse, then focuses its search once it's there.
  useEffect(() => {
    if (!searchAfterNavigate.current) return;
    const frame = requestAnimationFrame(() => {
      const field = pageSearch();
      if (field) {
        searchAfterNavigate.current = false;
        field.focus();
      }
    });
    return () => cancelAnimationFrame(frame);
  });

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.defaultPrevented || e.isComposing) return;
      const typing = isTypingTarget(e.target);
      const modifier = e.ctrlKey || e.metaKey || e.altKey;
      if (live.current.open) {
        if (e.key === 'Escape' || (e.key === '?' && !typing)) {
          e.preventDefault();
          setOpen(false);
        }
        return;
      }
      if (!live.current.enabled) return;
      // Page handlers, newest first; while a modal is open only the modal's own (modals close themselves on Esc).
      const modalOpen = !!document.querySelector('[aria-modal="true"]');
      const pageKeys = () => {
        if (typing) return;
        const entries = [...(stack.current ?? [])].reverse().filter((en) => en.modal === modalOpen && (!modifier || en.modifiers));
        if (entries.some((en) => en.handler.current?.(e))) e.preventDefault();
      };
      if (modalOpen) return pageKeys();
      if (e.key === 'Escape') {
        // A search field clears itself on Esc; an empty one gives up focus.
        const field = e.target;
        if ((field instanceof HTMLInputElement || field instanceof HTMLTextAreaElement) && typing && field.value === '') field.blur();
        return;
      }
      const result = matchShortcut(
        { key: e.key, ctrlKey: e.ctrlKey, metaKey: e.metaKey, altKey: e.altKey, typing, time: e.timeStamp },
        sequence.current,
        platform,
      );
      sequence.current = result.state;
      if (result.consumed) e.preventDefault();
      const action = result.action;
      if (action?.type === 'help') setOpen(true);
      else if (action?.type === 'search') focusSearch();
      else if (action?.type === 'tab') navigate(TAB_SHORTCUTS[action.index].path);
      if (!result.consumed) pageKeys();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [stack, setOpen, navigate, focusSearch]);

  return (
    <>
      {api.enabled && api.hint && !open && (
        <button type="button" className="kbd-hint" onClick={() => setOpen(true)} aria-label="Keyboard shortcuts (press ?)" aria-keyshortcuts="?">
          <span className="kbd-hint-sheen" aria-hidden="true" />
          <span className="kbd-hint-key" aria-hidden="true">?</span>
          <span>Shortcuts</span>
        </button>
      )}
      {open && <CheatSheet pathname={pathname} onClose={() => setOpen(false)} />}
    </>
  );
}

function CheatSheet({ pathname, onClose }: { pathname: string; onClose: () => void }) {
  const { enabled, hint, setHint } = useShortcuts();
  const [query, setQuery] = useState('');
  const filter = useRef<HTMLInputElement>(null);
  const groups = useMemo(() => filterShortcutGroups(shortcutGroups(pageForPath(pathname), platform), query), [pathname, query]);

  useEffect(() => {
    const before = document.activeElement as HTMLElement | null;
    const overflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    filter.current?.focus();
    return () => {
      document.body.style.overflow = overflow;
      before?.focus?.();
    };
  }, []);

  return (
    <div className="kbd-scrim" onClick={onClose}>
      <div className="kbd-sheet" role="dialog" aria-modal="true" aria-labelledby="kbd-title" onClick={(e) => e.stopPropagation()}>
        <div className="kbd-sheet-sheen" aria-hidden="true" />
        <div className="kbd-head">
          <div className="kbd-head-text">
            <h2 id="kbd-title">Keyboard shortcuts</h2>
            <p>
              {enabled ? (
                <>Press <kbd className="kbd-inline">?</kbd> anywhere to bring this back</>
              ) : (
                'Shortcuts are turned off. Turn them on in Settings.'
              )}
            </p>
          </div>
          <label className="kbd-filter">
            <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" aria-hidden="true">
              <circle cx="11" cy="11" r="7" />
              <path d="M20 20l-3.5-3.5" />
            </svg>
            <input ref={filter} type="search" placeholder="Filter shortcuts" aria-label="Filter shortcuts" value={query} onChange={(e) => setQuery(e.target.value)} />
          </label>
          <button type="button" className="kbd-close" onClick={onClose} aria-label="Close">
            <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" aria-hidden="true">
              <path d="M6 6l12 12M18 6L6 18" />
            </svg>
          </button>
        </div>
        <div className="kbd-groups">
          {groups.map((g) => (
            <section key={g.id} className={`kbd-group${g.current ? ' current' : ''}`} aria-label={g.title}>
              <h3>
                <span className="kbd-dot" aria-hidden="true" />
                {g.title}
              </h3>
              {g.shortcuts.map((s) => (
                <div key={s.label} className="kbd-row">
                  <span>{s.label}</span>
                  <span className="kbd-keys" aria-label={s.keys.join(' ')}>
                    {s.keys.map((k, i) => (KEY_WORDS.has(k) ? <span key={i} className="kbd-word" aria-hidden="true">{k}</span> : <kbd key={i} aria-hidden="true">{k}</kbd>))}
                  </span>
                </div>
              ))}
            </section>
          ))}
          {groups.length === 0 && <p className="kbd-empty">No shortcuts match “{query.trim()}”.</p>}
        </div>
        <div className="kbd-foot">
          <span>Shortcuts don't work while you're typing in a field. Press Esc first.</span>
          <span className="kbd-foot-actions">
            <Link to="/settings" onClick={onClose}>{enabled ? 'Turn off in Settings' : 'Turn on in Settings'}</Link>
            {enabled && (
              <button type="button" className="kbd-pill" onClick={() => setHint(!hint)}>
                {hint ? 'Hide hint' : 'Show hint'}
              </button>
            )}
          </span>
        </div>
      </div>
    </div>
  );
}

// ---------- Lists and grids of cards ----------

const DIRECTIONS: Record<string, Direction> = {
  ArrowUp: 'up',
  ArrowDown: 'down',
  ArrowLeft: 'left',
  ArrowRight: 'right',
  j: 'next',
  k: 'previous',
};

/**
 * Keys for a list or grid of cards: items are the elements with
 * `data-nav-item` inside `container`. j / k start moving (arrows once a card
 * has focus), Enter or o opens the focused card, + / − add or remove a copy:
 * through `onStep` with the item's `data-card-id`, else by clicking its
 * `data-key-add` / `data-key-remove` button.
 */
export function useListNav(container: RefObject<HTMLElement | null>, onStep?: (cardId: string, delta: 1 | -1) => void, enabled = true) {
  usePageKeys(
    (e) => {
      const root = container.current;
      if (!root) return false;
      const items = Array.from(root.querySelectorAll<HTMLElement>('[data-nav-item]')).filter((el) => el.offsetParent !== null);
      if (items.length === 0) return false;
      const current = items.findIndex((el) => el.contains(document.activeElement));
      const direction = DIRECTIONS[e.key];
      if (direction) {
        // Arrows scroll the page as usual until a card has focus.
        if (e.key.startsWith('Arrow') && current < 0) return false;
        const boxes = items.map((el) => {
          const r = el.getBoundingClientRect();
          return { top: r.top, left: r.left };
        });
        const next = items[nextItemIndex(boxes, current, direction)];
        (next.querySelector<HTMLElement>('a, button') ?? next).focus();
        return true;
      }
      if (current < 0) return false;
      const item = items[current];
      if (e.key === 'o') {
        item.querySelector<HTMLElement>('a')?.click();
        return true;
      }
      const delta = copyDelta(e.key);
      if (delta === null) return false;
      const cardId = item.dataset.cardId;
      if (onStep && cardId) onStep(cardId, delta);
      else {
        const button = item.querySelector<HTMLButtonElement>(delta > 0 ? '[data-key-add]' : '[data-key-remove]');
        if (button && !button.disabled) button.click();
      }
      return true;
    },
    { enabled },
  );
}

// The cards of the last list shown (Browse results, the collection, the deck
// builder), so the card page's ← / → can step through them.
let trail: readonly string[] = [];
export function setCardTrail(ids: readonly string[]) {
  trail = ids;
}
export function cardTrail(): readonly string[] {
  return trail;
}
