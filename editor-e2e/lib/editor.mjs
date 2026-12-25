// What a test needs to know about the editor and its relay: where things are
// on the page (read from the DOM), what the relay's document says, and where
// the canvas drew a given colour. Input still goes through Page's real-input
// methods; nothing here clicks or edits by script.
import { argbToRgb, findColor } from './png.mjs';
import { sleep } from './browser.mjs';
import { GENERATED } from './vocab.mjs';

export class Relay {
  constructor(port) { this.port = port; this.base = `http://127.0.0.1:${port}`; }

  async get(path) {
    const r = await fetch(this.base + path);
    if (!r.ok) throw new Error(`relay GET ${path}: ${r.status}`);
    return r.text();
  }

  /** Makes [screen] the relay's active screen: the one the editor opens. Scratch relays only. */
  async setActive(screen, project = 'default') {
    const r = await fetch(`${this.base}/active?project=${project}&screen=${screen}`, { method: 'POST' });
    if (!r.ok) throw new Error(`relay POST /active: ${r.status}`);
  }

  /**
   * Why the document of [query] (`project=…&screen=…` or `&component=…`) is not in its file yet,
   * or null. The relay writes ~400 ms after an edit, and its `writeBack` names the version it wrote
   * (or refused).
   */
  async unwritten(query) {
    const r = await fetch(`${this.base}/source?${query}`);
    if (r.status === 404) return null; // the document is gone
    if (!r.ok) throw new Error(`relay GET /source?${query}: ${r.status}`);
    const { version, writeBack } = await r.json();
    if (version === 0 || writeBack?.version >= version) return null;
    return `the relay has not written version ${version} of ${query} (written: ${writeBack?.version ?? 'none'})`;
  }

  /** The screen's document as a plain tree: { handle, type, props: {name: literal|{bind}}, children }. */
  async doc(screen, project = 'default') {
    return this.tree(`/doc?project=${project}&screen=${screen}`);
  }

  /** A component's body as the same plain tree (its handles are definition-local). */
  async componentDoc(name, project = 'default') {
    return this.tree(`/doc?project=${project}&component=${name}`);
  }

  async tree(path) {
    const d = JSON.parse(await this.get(path));
    const lit = (v) => {
      if (!v || typeof v !== 'object') return v;
      if ('s' in v) return v.s; if ('i' in v) return v.i; if ('d' in v) return v.d; if ('b' in v) return v.b;
      if (v.field) return { bind: v.field };
      return v;
    };
    const conv = (n) => ({
      handle: n.handle, type: n.type,
      props: Object.fromEntries(Object.entries(n.props ?? {}).map(([k, v]) => [k, lit(v)])),
      // A generated node's colours are modifier values (`background`), kept raw: vocab.hasColor reads them.
      modifiers: n.modifiers ?? {},
      children: (n.children ?? []).map(conv),
    });
    return conv(d.root);
  }

  /** The project's component specs (with their definition bodies, whose ids are definition-local). */
  async components(project = 'default') {
    return JSON.parse(await this.get(`/components?project=${project}`));
  }
}

/** Every node of [tree] (a relay doc or a component body), depth first. */
export function nodes(tree) {
  const out = [];
  const walk = (n) => { out.push(n); (n.children ?? []).forEach(walk); };
  walk(tree);
  return out;
}

export class Editor {
  constructor(page, { url, relay }) {
    this.page = page; this.url = url; this.relay = relay;
    this.docs = new Set(); // the documents this test's page edited, as relay queries (kept across reloads)
  }

  /**
   * Waits until the editor's edits are finished: the page has no request in flight (an edit is
   * sent as it is committed, so none is then on its way) and the relay has written each document
   * the page edited to its file. Those two states end a write-back; no fixed sleep does.
   */
  async settle({ timeout = 15000 } = {}) {
    const end = Date.now() + timeout;
    for (;;) {
      const why = await this.busy();
      if (!why) return;
      if (Date.now() > end) throw new Error(`the editor's edit never settled: ${why}`);
      await sleep(50);
    }
  }

  /** Why the edits are not finished yet, or null. */
  async busy() {
    const page = await this.page.eval('window.__e2e ? { inFlight: window.__e2e.inFlight, docs: [...window.__e2e.docs] } : null');
    page?.docs.forEach((d) => this.docs.add(d));
    if (page?.inFlight) return `${page.inFlight} request(s) of the page in flight`;
    for (const query of this.docs) {
      const why = await this.relay.unwritten(query);
      if (why) return why;
    }
    return null;
  }

  /** Clicks Undo until it is disabled (at most [max] times), each step finished before the next. */
  async undoAll(max = 6) {
    await this.settle(); // until an edit's reply arrives, Undo is still disabled
    for (let i = 0; i < max && !(await this.undoRedo()).undo.disabled; i++) await this.clickUndo();
  }

  /** Opens the editor on [screen] and waits until the outline lists it and the canvas has drawn [readyColor]. */
  async open(screen, { readyColor } = {}) {
    this.screen = screen;
    await this.relay.setActive(screen);
    const t0 = Date.now();
    await this.page.goto(`${this.url}/?relay=${this.relay.port}`);
    await this.page.waitFor(`document.querySelectorAll('.tree-row').length > 0`,
      { timeout: 60000, message: 'the outline never listed any node (editor did not load, or cannot reach the relay)' });
    this.outlineReadyMs = Date.now() - t0;
    // Compose Multiplatform 1.11's ComposeViewport draws into a canvas inside an open shadow
    // root on a descendant (#PreviewHost > div > div::shadow > div > canvas); earlier versions
    // put the canvas in the light DOM. Search both.
    await this.page.waitFor(`(() => {
        const has = (root) => root.querySelector('canvas') != null
          || [...root.querySelectorAll('*')].some((e) => e.shadowRoot != null && has(e.shadowRoot));
        const h = document.querySelector('#PreviewHost');
        return h != null && has(h); })()`,
      { timeout: 30000, message: 'the canvas was never created' });
    if (readyColor != null) {
      await this.waitForColor(readyColor, { message: 'the canvas never drew the screen' });
    } else {
      await sleep(1000);
    }
    this.canvasReadyMs = Date.now() - t0;
  }

  /** The outline's rows: { text, type, selected, depth, rect }. */
  async outline() {
    return this.page.eval(`[...document.querySelectorAll('.tree-row')].map(r => {
      const b = r.getBoundingClientRect();
      return { text: r.textContent, type: r.querySelector('.t')?.textContent ?? '', selected: r.classList.contains('selected'),
        indent: parseFloat(r.style.paddingLeft) || 0, rect: { x: b.x, y: b.y, width: b.width, height: b.height } };
    })`);
  }

  /** The selected outline rows' texts. */
  async selectedRows() {
    return this.page.eval(`[...document.querySelectorAll('.tree-row.selected')].map(r => r.textContent)`);
  }

  /** The properties panel's header line, e.g. "SummaryCard #5 · component", or its empty-state text. */
  async propsHeader() {
    return this.page.eval(`document.querySelector('.pane.right .card')?.firstElementChild?.textContent ?? null`);
  }

  /** The selected node's handle, read from the properties header ("<Type> #<id>…"), or null. */
  async selectedHandle() {
    const h = await this.propsHeader();
    const m = /#(\d+)/.exec(h ?? '');
    if (m) return +m[1];
    // The generated panel's header for a plain widget is its type alone, and the `#n` on its next line is the
    // widget's overload tag (`Box#1`), not the node's handle. The handle is the selected outline row's place in
    // the relay's document (the outline is the document in order: the smoke test asserts it).
    if (!GENERATED) return null;
    const rows = await this.outline();
    const i = rows.findIndex((r) => r.selected);
    if (i < 0) return null;
    // The breadcrumb ("overview › SummaryCard") shows only while a component is open: its last place is the document.
    const places = await this.page.eval(`(() => {
      const c = document.querySelector('.crumbs');
      if (!c || getComputedStyle(c).display === 'none') return null;
      return [...c.querySelectorAll('.crumb')].map(e => e.textContent.trim()).filter(t => t !== 'Done' && t !== '')
        .map(t => t.replace(/^[▢◇]\\s*/, ''));
    })()`);
    const doc = places?.length > 1 ? await this.relay.componentDoc(places[places.length - 1]) : await this.relay.doc(this.screen);
    return nodes(doc)[i]?.handle ?? null;
  }

  /**
   * Real-clicks the outline row at [index] (wheeling the pane to it), on its type label: a row
   * can start with a disclosure triangle, and a click there collapses instead of selecting.
   */
  async clickOutlineRow(index, { settle = 60 } = {}) {
    const where = () => this.page.eval(`(() => {
      const r = document.querySelectorAll('.tree-row')[${index}];
      if (!r) return null;
      const b = (r.querySelector('.t') ?? r).getBoundingClientRect();
      // The outline scrolls on its own (in an older editor, the whole pane does).
      const pane = (r.closest('[role=tree]') ?? r.closest('.pane')).getBoundingClientRect();
      return { x: b.x + Math.min(b.width / 2, 30), y: b.y + b.height / 2,
        above: b.top < pane.top, below: b.bottom > Math.min(pane.bottom, innerHeight) };
    })()`);
    let p = await where();
    if (!p) throw new Error(`no outline row ${index}`);
    // Out of view: wheel the outline's pane (a real wheel) until it is in view.
    for (let i = 0; i < 30 && (p.above || p.below); i++) {
      await this.page.wheel(120, 600, p.below ? 200 : -200, { settle: 60 });
      p = await where();
    }
    if (p.above || p.below) throw new Error(`outline row ${index} never scrolled into view`);
    // The outline re-renders synchronously on a click; [settle] covers the canvas's overlay tick.
    await this.page.click(p.x, p.y, { settle });
  }

  /** Real-clicks the first outline row whose type is [type] (and whose text includes [text]). */
  async clickOutlineRowOf(type, text = '') {
    const rows = await this.outline();
    const i = rows.findIndex((r) => r.type === type && r.text.includes(text));
    if (i < 0) throw new Error(`no outline row for ${type} ${text}`.trim());
    await this.clickOutlineRow(i);
  }

  /**
   * Clears the selection with real input: Escape (which also deselects on a click
   * into empty canvas). An editor without that (before E34) keeps its selection;
   * then the outline's root row is clicked, so "what a click selects" starts from
   * a known state either way. Returns the handle selected afterwards (null = none).
   */
  async clearSelection(rootHandle) {
    await this.page.press('Escape', { settle: 80 });
    if ((await this.selectedHandle()) != null) {
      await this.clickOutlineRow(0);
      const h = await this.selectedHandle();
      if (h !== rootHandle) throw new Error(`could not reset the selection (it is ${h})`);
      return h;
    }
    return null;
  }

  /**
   * The centre (page px) of the first element matching [selector] whose text includes [text]
   * (or is exactly [text], with [exact]); null if none.
   */
  async centreOf(selector, text = '', { exact = false } = {}) {
    return this.page.eval(`(() => {
      const want = ${JSON.stringify(text)};
      const e = [...document.querySelectorAll(${JSON.stringify(selector)})]
        .find(e => (${exact} ? e.textContent.trim() === want : e.textContent.includes(want)) && e.getBoundingClientRect().width > 0);
      if (!e) return null;
      const b = e.getBoundingClientRect();
      return { x: b.x + b.width / 2, y: b.y + b.height / 2 };
    })()`);
  }

  /** Real-clicks the first element matching [selector] whose text includes [text]. */
  async clickOn(selector, text = '', opts = {}) {
    const c = await this.centreOf(selector, text, opts);
    if (!c) throw new Error(`nothing to click: ${selector} ${JSON.stringify(text)}`);
    await this.page.click(c.x, c.y, opts);
  }

  /** The toolbar's Undo and Redo buttons: { undo: {disabled, title}, redo: {…} }. */
  async undoRedo() {
    return this.page.eval(`(() => {
      const f = (w) => { const b = [...document.querySelectorAll('.topbar button')].find(b => b.textContent.includes(w));
        return b ? { disabled: b.disabled || b.hasAttribute('disabled'), title: b.title } : null; };
      return { undo: f('Undo'), redo: f('Redo') };
    })()`);
  }

  async clickUndo() { await this.clickOn('.topbar button', 'Undo'); await this.settle(); }
  async clickRedo() { await this.clickOn('.topbar button', 'Redo'); await this.settle(); }

  /** The save pill's text ("Saved", "Change refused", …). */
  async pill() {
    return this.page.eval(`document.querySelector('.topbar .pill')?.textContent ?? null`);
  }

  /** The breadcrumb's text while a component is open (null when hidden, i.e. editing the screen). */
  async crumbs() {
    return this.page.eval(`(() => { const c = document.querySelector('.crumbs');
      return c && getComputedStyle(c).display !== 'none' ? c.textContent : null; })()`);
  }

  /** The text of the canvas hint, while it shows (null otherwise). */
  async canvasHint() {
    return this.page.eval(`(() => { const h = document.querySelector('.canvas-hint');
      return h && getComputedStyle(h).display !== 'none' ? h.textContent : null; })()`);
  }

  /** The properties field labelled [label] (its value and centre), or null. */
  async propField(label) {
    return this.page.eval(`(() => {
      // A property row (.prop: label, control, actions) or an older label-and-field .row.
      const rows = [...document.querySelectorAll('.pane.right .prop, .pane.right .row')];
      const row = rows.find(r => r.querySelector('.prop-label, label')?.textContent === ${JSON.stringify(label)});
      const f = row?.querySelector('textarea, input:not([type=color]):not([hidden])');
      if (!f) return null;
      // The generated inspector lists every parameter, so a row can lie below the panel's fold: bring it in.
      f.scrollIntoView({ block: 'center' });
      const b = f.getBoundingClientRect();
      return { value: f.value, x: b.x + Math.min(b.width / 2, 40), y: b.y + b.height / 2, tag: f.tagName };
    })()`);
  }

  /**
   * Real-clicks into the field labelled [label], moves the caret to its end and types [text].
   * A typed edit is written when it is committed (E11): pass `{ commit: true }` to press Enter
   * after typing; without it the field keeps the uncommitted text and focus.
   */
  async appendToField(label, text, { commit = false } = {}) {
    const f = await this.propField(label);
    if (!f) throw new Error(`no properties field labelled ${label}`);
    await this.page.click(f.x, f.y);
    await this.page.caretToEnd();
    await this.page.type(text);
    if (commit) await this.page.press('Enter');
    return f.value;
  }

  /** The phone frame's rect (page px). */
  async frameRect() {
    return this.page.eval(`(() => { const b = document.getElementById('PreviewHost').getBoundingClientRect();
      return { x: b.x, y: b.y, width: b.width, height: b.height }; })()`);
  }

  /** The rect the selection overlay outlines (page px), or null when hidden. */
  async selectionOverlay() {
    return this.page.eval(`(() => {
      const host = document.getElementById('PreviewHost');
      // The selection box is the frame's solid-bordered, click-through child (the hover box is dashed).
      const o = [...host.parentElement.children].find(e => e !== host && e.style.pointerEvents === 'none' && e.style.borderTopStyle === 'solid');
      if (!o || o.style.display === 'none') return null;
      // Its content box is the selected node's rect; the border is drawn outside it.
      const b = o.getBoundingClientRect();
      return { x: b.x + o.clientLeft, y: b.y + o.clientTop, width: o.clientWidth, height: o.clientHeight };
    })()`);
  }

  /** Where the canvas drew [argb] (a Kotlin ARGB int) inside the frame, in page px; null if nowhere. */
  async findColor(argb, { name, minPixels = 40 } = {}) {
    const frame = await this.frameRect();
    const img = await this.page.capture(frame, name);
    return findColor(img, argbToRgb(argb), { origin: img.origin, minPixels });
  }

  async waitForColor(argb, { timeout = 20000, message } = {}) {
    const end = Date.now() + timeout;
    for (;;) {
      const hit = await this.findColor(argb);
      if (hit) return hit;
      if (Date.now() > end) throw new Error(message ?? `the canvas never drew colour ${argb}`);
      await sleep(250);
    }
  }

  /** Widths of the left and right panes (0 when collapsed / hidden). */
  async paneWidths() {
    return this.page.eval(`(() => {
      const w = (sel) => { const e = document.querySelector(sel); if (!e) return null;
        return getComputedStyle(e).display === 'none' ? 0 : e.getBoundingClientRect().width; };
      return { left: w('.pane.left'), right: w('.pane.right') };
    })()`);
  }
}
