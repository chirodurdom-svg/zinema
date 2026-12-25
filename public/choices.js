/** The browser draws the list of a <select> itself, without glass. On a PC this list takes its place; the <select> keeps the value. */
export function choices() {
  let box = null, of = null;
  const shut = (back) => { if (!box) return; const b = box, s = of; box = of = null; b.classList.add('out'); setTimeout(() => b.remove(), 170); s.setAttribute('aria-expanded', 'false'); if (back) s.focus(); };
  const take = (n) => { const s = of; shut(true); if (s.selectedIndex === n) return; s.selectedIndex = n; for (const e of ['input', 'change']) s.dispatchEvent(new Event(e, { bubbles: true })); };
  const show = (s) => {
    shut(); of = s; box = document.createElement('div'); box.className = 'picks'; box.setAttribute('role', 'listbox'); box.setAttribute('aria-label', s.getAttribute('aria-label') || s.name || 'Choose');
    [...s.options].forEach((o, i) => { const b = document.createElement('button'); b.type = 'button'; b.textContent = o.text; b.disabled = o.disabled; b.setAttribute('role', 'option'); b.setAttribute('aria-selected', i === s.selectedIndex); b.onclick = () => take(i); box.append(b); });
    document.body.append(box); s.setAttribute('aria-expanded', 'true');
    const r = s.getBoundingClientRect(), under = innerHeight - r.bottom - 16, above = r.top - 16, up = under < Math.min(box.scrollHeight, 260) && above > under; box.style.minWidth = r.width + 'px'; box.style.maxHeight = Math.min(380, up ? above : under) + 'px';
    box.style.left = Math.max(10, Math.min(r.right - box.offsetWidth, innerWidth - box.offsetWidth - 10)) + 'px'; box.style.top = (up ? r.top - box.offsetHeight - 6 : r.bottom + 6) + 'px'; box.style.transformOrigin = up ? 'bottom' : 'top';
    const now = box.children[s.selectedIndex]; now?.scrollIntoView({ block: 'nearest' }); now?.focus({ preventScroll: true });
  };
  document.addEventListener('mousedown', (e) => { const s = e.target.closest?.('select'); if (s && !s.disabled && !e.button) { e.preventDefault(); if (of === s) shut(true); else show(s); } else if (box && !box.contains(e.target)) shut(); }, true);
  document.addEventListener('keydown', (e) => {
    if (box) {
      const l = [...box.children].filter((b) => !b.disabled), n = l.indexOf(document.activeElement), to = { ArrowDown: n + 1, ArrowUp: n - 1, Home: 0, End: l.length - 1 }[e.key];
      if (to != null) l[Math.max(0, Math.min(l.length - 1, to))].focus();
      else if (e.key === 'Escape' || e.key === 'Tab') shut(true);
      else if (e.key === 'Enter' || e.key === ' ') { if (n >= 0) l[n].click(); }
      else if (e.key.length === 1) l.find((b, i) => i > n && b.textContent.toLowerCase().startsWith(e.key.toLowerCase()))?.focus();
      e.preventDefault(); e.stopPropagation();
    } else if (e.target.matches?.('select') && ['Enter', ' ', 'ArrowDown', 'ArrowUp'].includes(e.key)) { e.preventDefault(); e.stopPropagation(); show(e.target); }
  }, true);
  document.addEventListener('scroll', (e) => { if (box && e.target !== box) shut(); }, true); for (const e of ['resize', 'popstate', 'blur']) addEventListener(e, () => shut());
}
