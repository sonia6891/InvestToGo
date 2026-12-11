// 縫線 (stitch) set, two more subjects in the same paper-cut-and-running-stitch hand as stitch.mjs:
//   chest       → the 怪獸's hoard: a rust treasure chest with navy straps and a mustard hasp, lid tipped open,
//                 a few coins peeking out of the dark gap. It stands in for both pocket and pocket_icon (one file,
//                 as the old tote was).
//   import_doc  → 券商持有資料: a cream statement sheet with a header strip and table rows, a bold mustard arrow
//                 pointing down into a navy tray the sheet is tucked into.
// Usage: node stitch_chest_import.mjs [<dir> …]   (default: design/3d/chest-import/stitch)
//
// stitch.mjs draws its whole set the moment it is imported and leans on roughjs for the paper's ragged edge, so
// its helpers are copied here and the rough fill is redone dependency-free: every cut edge becomes a cubic whose
// end points and control points are nudged by a small fixed-seed jitter (about the size roughjs gives at
// roughness 0.55). Each file draws from its own PRNG seeded from its name, so a re-run writes byte-identical files.
// Palette, shadow offset (3 4) and opacity, stitch width 2.2 and dash 6 5, thread widths, the 200-unit art box with
// 22 of padding (viewBox -22 -22 244 244, 400×400) all match stitch.mjs. The shadow is written the way the app
// copies in App/Assets.xcassets/Skins/stitch carry it (fill="#503418" fill-opacity="0.24"), not as rgba(), so the
// files can be dropped into the asset catalog as they are. Imports nothing outside node:fs and node:path.
import fs from 'node:fs';
import path from 'node:path';

const C = { navy: '#2F4A6D', mustard: '#E3A82B', rust: '#C9573F', cream: '#F7F0E1', olive: '#7C8C4B', kraft: '#E9DCC3' };
const KRAFT2 = '#EADFC8'; // the second paper stitch.mjs uses for the map's middle panel
const LINE = '#D2BE98';   // the stitch skin's `line` colour: the inside of the tray
const SHADOW = 'fill="#503418" fill-opacity="0.24"';

// ---- deterministic randomness: mulberry32, seeded per file from its name (FNV-1a)
function mulberry32(a) {
  return () => {
    a = (a + 0x6D2B79F5) | 0;
    let t = Math.imul(a ^ (a >>> 15), 1 | a);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}
const fnv = s => [...s].reduce((h, c) => Math.imul(h ^ c.charCodeAt(0), 16777619) >>> 0, 2166136261);
let rand = mulberry32(1);
const jit = amp => (rand() * 2 - 1) * amp;

// ---- geometry helpers (inset, P, rectPts copied from stitch.mjs)
const f = v => +v.toFixed(2);
const P = pts => 'M' + pts.map(([x, y]) => `${f(x)} ${f(y)}`).join(' L') + ' Z';
const circleD = (cx, cy, r) => `M${cx - r} ${cy} a${r} ${r} 0 1 0 ${r * 2} 0 a${r} ${r} 0 1 0 ${-r * 2} 0 Z`;
function inset(pts, d) {
  // offset a simple polygon inward by d
  let a = 0; for (let i = 0; i < pts.length; i++) { const [x1, y1] = pts[i], [x2, y2] = pts[(i + 1) % pts.length]; a += x1 * y2 - x2 * y1; }
  const s = a > 0 ? 1 : -1, n = pts.length, lines = [];
  for (let i = 0; i < n; i++) {
    const [x1, y1] = pts[i], [x2, y2] = pts[(i + 1) % n]; const len = Math.hypot(x2 - x1, y2 - y1) || 1;
    const nx = -(y2 - y1) / len * s, ny = (x2 - x1) / len * s;
    lines.push([[x1 + nx * d, y1 + ny * d], [x2 + nx * d, y2 + ny * d]]);
  }
  return lines.map((l, i) => {
    const m = lines[(i - 1 + n) % n];
    const [[x1, y1], [x2, y2]] = m, [[x3, y3], [x4, y4]] = l;
    const den = (x1 - x2) * (y3 - y4) - (y1 - y2) * (x3 - x4);
    if (Math.abs(den) < 1e-6) return l[0];
    const t = ((x1 - x3) * (y3 - y4) - (y1 - y3) * (x3 - x4)) / den;
    return [x1 + t * (x2 - x1), y1 + t * (y2 - y1)];
  });
}
const rectPts = (x, y, w, h) => [[x, y], [x + w, y], [x + w, y + h], [x, y + h]];
const ring = (cx, cy, r, n = 48) => Array.from({ length: n }, (_, i) => {
  const a = Math.PI + i / n * Math.PI * 2; return [cx + Math.cos(a) * r, cy + Math.sin(a) * r];
});
const rot = (pts, cx, cy, deg) => {
  const a = deg * Math.PI / 180, c = Math.cos(a), s = Math.sin(a);
  return pts.map(([x, y]) => [cx + (x - cx) * c - (y - cy) * s, cy + (x - cx) * s + (y - cy) * c]);
};
const move = (pts, dx, dy) => pts.map(([x, y]) => [x + dx, y + dy]);

// ---- the paper's ragged edge, in place of roughjs: one jittered cubic per edge (long straight edges) or a
// gently jittered smooth run (densely sampled curves, where per-vertex jitter is scaled down with the edge length).
function roughD(pts) {
  const n = pts.length;
  const J = pts.map((p, i) => {
    const q = pts[(i + 1) % n], len = Math.hypot(q[0] - p[0], q[1] - p[1]);
    const a = Math.min(1.1, len * 0.05);
    return [p[0] + jit(a), p[1] + jit(a)];
  });
  let d = `M${f(J[0][0])} ${f(J[0][1])}`;
  for (let i = 0; i < n; i++) {
    const a = J[i], b = J[(i + 1) % n], len = Math.hypot(b[0] - a[0], b[1] - a[1]);
    const w = Math.min(1.6, len * 0.03);
    const c1 = [a[0] + (b[0] - a[0]) * 0.3 + jit(w), a[1] + (b[1] - a[1]) * 0.3 + jit(w)];
    const c2 = [a[0] + (b[0] - a[0]) * 0.7 + jit(w), a[1] + (b[1] - a[1]) * 0.7 + jit(w)];
    d += ` C${f(c1[0])} ${f(c1[1])}, ${f(c2[0])} ${f(c2[1])}, ${f(b[0])} ${f(b[1])}`;
  }
  return d + ' Z';
}

// ---- drawing primitives (return svg strings), as in stitch.mjs
const cutPts = (pts, fill) => `<path d="${P(pts)}" ${SHADOW} transform="translate(3 4)"/><path d="${roughD(pts)}" fill="${fill}" stroke="none"/>`;
const stitch = (d, thread, w = 2.2) => `<path d="${d}" fill="none" stroke="${thread}" stroke-width="${w}" stroke-dasharray="6 5" stroke-linecap="round" stroke-linejoin="round"/>`;
const poly = (pts, fill, thread, d = 6, w = 2.2) => cutPts(pts, fill) + (thread ? stitch(P(inset(pts, d)), thread, w) : '');
const disc = (cx, cy, r, fill, thread, d = 6, w = 2.2) =>
  `<path d="${circleD(cx, cy, r)}" ${SHADOW} transform="translate(3 4)"/><path d="${roughD(ring(cx, cy, r, 12))}" fill="${fill}" stroke="none"/>` +
  (thread ? stitch(circleD(cx, cy, r - d), thread, w) : '');
const thread = (d, color, w = 3) => `<path d="${d}" fill="none" stroke="${color}" stroke-width="${w}" stroke-linecap="round" stroke-linejoin="round"/>`;
// a flat piece with no shadow (the dark inside of the chest and the tray: they sit behind, not on top)
const flat = (pts, fill) => `<path d="${roughD(pts)}" fill="${fill}" stroke="none"/>`;

function svg(w, h, body, pad = 0) {
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="${-pad} ${-pad} ${w + pad * 2} ${h + pad * 2}" width="${w * 2}" height="${h * 2}">${body}</svg>`;
}
const icon = body => svg(200, 200, body, 22);

// ---- chest: the lid is drawn closed, then lifted and tipped back about its left hinge so the gap opens to the right
const HINGE = [26, 102], TIP = -10, LIFT = -9;
const domeY = x => 82 - 34 * Math.sqrt(Math.max(0, 1 - ((x - 100) / 74) ** 2));
const lidRing = () => {
  const dome = []; for (let i = 0; i <= 24; i++) { const x = 26 + i / 24 * 148; dome.push([x, domeY(x)]); }
  return [[26, 102], ...dome, [174, 102]];
};
const openLid = pts => move(rot(pts, HINGE[0], HINGE[1], TIP), 0, LIFT);
// coins: plain mustard paper discs (as in the dividends jar); the big ones get a navy running stitch
const coin = (cx, cy, r) => disc(cx, cy, r, C.mustard, r >= 15 ? C.navy : null, 4.5, 2);

function chest() {
  const lid = openLid(lidRing());
  const body = rectPts(28, 104, 144, 70);
  // the dark inside: from the body's rim up to (and a little under) the lid's lifted edge
  const [eL, eR] = openLid([[34, 98], [166, 98]]);
  const inside = [[32, 110], eL, eR, [168, 110]];
  // straps on the lid follow the lid
  const lidStrap = x => openLid([[x, 102], ...[0, 4, 8, 12, 16].map(t => [x + t, domeY(x + t)]), [x + 16, 102]]);
  return icon(
    flat(inside, C.navy) +
    coin(64, 102, 12) + coin(150, 78, 13) + coin(162, 98, 12) + coin(138, 96, 16) +
    poly(body, C.rust, C.cream, 7) +
    poly(rectPts(48, 104, 16, 70), C.navy) + poly(rectPts(136, 104, 16, 70), C.navy) +
    poly(lid, C.rust, C.cream, 7) +
    poly(lidStrap(48), C.navy) + poly(lidStrap(136), C.navy) +
    // the lock plate on the body's lip, a navy keyhole
    poly([[87, 98], [113, 98], [113, 124], [100, 134], [87, 124]], C.mustard, C.navy, 4.5, 2) +
    disc(100, 111, 5, C.navy) + thread('M100 113 L100 122', C.navy, 4.5) +
    // one coin has rolled out and leans on the chest's foot
    coin(168, 164, 16));
}

// ---- import_doc: a statement sheet with a dog-eared corner, sliding into a tray, a big arrow pointing in
function importDoc() {
  const sheet = [[30, 22], [110, 22], [134, 46], [134, 168], [30, 168]];
  const rows = [84, 104, 124].map(y => `M46 ${y} L68 ${y} M80 ${y} L${y === 104 ? 104 : 112} ${y}`).join(' ');
  return icon(
    // the tray's back lip and inside
    flat([[34, 120], [166, 120], [180, 138], [20, 138]], LINE) +
    poly(sheet, C.cream, C.navy, 6) +
    poly([[110, 22], [110, 46], [134, 46]], KRAFT2) +
    poly(rectPts(44, 54, 76, 16), C.rust) +
    thread(rows, C.navy, 4) +
    // the arrow, coming down into the tray
    poly([[136, 14], [162, 14], [162, 86], [184, 86], [149, 128], [114, 86], [136, 86]], C.mustard, C.navy, 5) +
    // the tray's front
    poly([[16, 134], [184, 134], [172, 186], [28, 186]], C.navy, C.cream, 7));
}

const I = { chest, import_doc: importDoc };
const here = path.dirname(new URL(import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, '$1'));
const OUT = process.argv.slice(2).length ? process.argv.slice(2) : [path.resolve(here, '../../chest-import/stitch')];
for (const dir of OUT) fs.mkdirSync(dir, { recursive: true });
for (const [n, draw] of Object.entries(I)) {
  rand = mulberry32(fnv(n));
  const s = draw();
  for (const dir of OUT) fs.writeFileSync(path.join(dir, `${n}.svg`), s);
}
console.log('ok', Object.keys(I).join(', '), '→', OUT.join(', '));
