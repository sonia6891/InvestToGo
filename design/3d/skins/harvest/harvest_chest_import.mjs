// 收成 (harvest) set, two more subjects in the same cut-paper hand as harvest.mjs:
//   chest       → the 怪獸's hoard: a wooden harvest chest, lid propped open, square-holed coins and rice inside.
//                 It stands in for both pocket and pocket_icon (one file, as the old basket was).
//   import_doc  → 券商持有資料: a statement sheet with table rows, a bold arrow pushing it down into a tray.
// Usage: node harvest_chest_import.mjs [<dir> …]   (default: design/3d/chest-import/harvest)
// Deterministic: each file draws from its own fixed-seed PRNG (seeded from its name), so a re-run writes
// byte-identical files. The helpers below are copied verbatim from harvest.mjs (that script draws its whole set as
// soon as it is imported, so it cannot be imported for its helpers); harvest.mjs and its outputs are untouched.
// Imports nothing outside node:fs and node:path.
import fs from 'node:fs';
import path from 'node:path';

const C = { gold: '#E9C46A', deep: '#B7791F', green: '#5E7D32', paper: '#FFFAEC', ink: '#3A2614' };
const SHADOW = 'rgba(80,52,24,.24)';
const JITTER = 1.5;

// ---- deterministic randomness: mulberry32, seeded from the file name (FNV-1a) — as in harvest.mjs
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
const wobble = (amp = JITTER) => (rand() * 2 - 1) * amp;

// ---- geometry (from harvest.mjs)
const f = v => +v.toFixed(1);
const D = ring => 'M' + ring.map(([x, y]) => `${f(x)} ${f(y)}`).join(' L') + ' Z';
const lerp = (a, b, t) => [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t];
const circle = (cx, cy, r, n = 40, rot = 0) => Array.from({ length: n }, (_, i) => {
  const a = rot + i / n * Math.PI * 2; return [cx + Math.cos(a) * r, cy + Math.sin(a) * r];
});
const rect = (x, y, w, h) => [[x, y], [x + w, y], [x + w, y + h], [x, y + h]];
function cubic(p0, p1, p2, p3, n = 24) {
  const out = [];
  for (let i = 0; i <= n; i++) {
    const t = i / n, u = 1 - t;
    out.push([u * u * u * p0[0] + 3 * u * u * t * p1[0] + 3 * u * t * t * p2[0] + t * t * t * p3[0],
      u * u * u * p0[1] + 3 * u * u * t * p1[1] + 3 * u * t * t * p2[1] + t * t * t * p3[1]]);
  }
  return out;
}
// Offset a simple polygon inward by d (outward when d < 0), mitring the corners.
function inset(pts, d) {
  let a = 0; for (let i = 0; i < pts.length; i++) { const [x1, y1] = pts[i], [x2, y2] = pts[(i + 1) % pts.length]; a += x1 * y2 - x2 * y1; }
  const s = a > 0 ? 1 : -1, n = pts.length, lines = [];
  for (let i = 0; i < n; i++) {
    const [x1, y1] = pts[i], [x2, y2] = pts[(i + 1) % n]; const len = Math.hypot(x2 - x1, y2 - y1) || 1;
    const nx = -(y2 - y1) / len * s, ny = (x2 - x1) / len * s;
    lines.push([[x1 + nx * d, y1 + ny * d], [x2 + nx * d, y2 + ny * d]]);
  }
  return lines.map((l, i) => {
    const [[x1, y1], [x2, y2]] = lines[(i - 1 + n) % n], [[x3, y3], [x4, y4]] = l;
    const den = (x1 - x2) * (y3 - y4) - (y1 - y2) * (x3 - x4);
    if (Math.abs(den) < 1e-6) return l[0];
    const t = ((x1 - x3) * (y3 - y4) - (y1 - y3) * (x3 - x4)) / den;
    return [x1 + t * (x2 - x1), y1 + t * (y2 - y1)];
  });
}
// Scissor edges: long edges are split so they waver, and every vertex moves by up to ±JITTER.
function scissor(ring, seg = 14, amp = JITTER) {
  const out = [];
  for (let i = 0; i < ring.length; i++) {
    const a = ring[i], b = ring[(i + 1) % ring.length], k = Math.max(1, Math.ceil(Math.hypot(b[0] - a[0], b[1] - a[1]) / seg));
    for (let j = 0; j < k; j++) { const p = lerp(a, b, j / k); out.push([p[0] + wobble(amp), p[1] + wobble(amp)]); }
  }
  return out;
}
// A band of paper along a polyline; width(t) gives its width from start (t = 0) to end (t = 1).
function strip(line, width) {
  const L = [], R = [];
  line.forEach((p, i) => {
    const a = line[Math.max(0, i - 1)], b = line[Math.min(line.length - 1, i + 1)];
    const len = Math.hypot(b[0] - a[0], b[1] - a[1]) || 1, nx = -(b[1] - a[1]) / len, ny = (b[0] - a[0]) / len;
    const w = (typeof width === 'function' ? width(i / (line.length - 1)) : width) / 2;
    L.push([p[0] + nx * w, p[1] + ny * w]); R.push([p[0] - nx * w, p[1] - ny * w]);
  });
  return L.concat(R.reverse());
}
// A pointed lens (a rice grain, a leaf tip) centred on c, long along angle a.
function lens(c, a, len, wid, n = 7) {
  const ux = Math.cos(a), uy = Math.sin(a), pts = [];
  for (let i = 0; i <= n; i++) { const t = i / n, x = (t - 0.5) * len, y = Math.sin(Math.PI * t) ** 0.8 * wid / 2; pts.push([c[0] + ux * x - uy * y, c[1] + uy * x + ux * y]); }
  for (let i = n - 1; i > 0; i--) { const t = i / n, x = (t - 0.5) * len, y = -(Math.sin(Math.PI * t) ** 0.8) * wid / 2; pts.push([c[0] + ux * x - uy * y, c[1] + uy * x + ux * y]); }
  return pts;
}

// ---- paper pieces (from harvest.mjs)
function cut(rings, fill, { seg = 14, amp = JITTER } = {}) {
  const list = typeof rings[0][0] === 'number' ? [rings] : rings;
  const d = list.map(r => D(scissor(r, seg, amp))).join(' ');
  const rule = list.length > 1 ? ' fill-rule="evenodd"' : '';
  return `<path d="${d}" fill="${SHADOW}"${rule} transform="translate(3 4)"/>\n<path d="${d}" fill="${fill}"${rule}/>\n`;
}
const layered = (ring, fill, light, d = 6) => cut(ring, fill) + cut(inset(ring, d), light);
const disc = (cx, cy, r, fill, light, d = 6) => cut(circle(cx, cy, r, Math.max(24, Math.round(r * 0.9))), fill) +
  (light ? cut(circle(cx, cy, r - d, Math.max(24, Math.round(r * 0.9))), light) : '');
const grain = (c, a, len, wid, top = C.gold, under = C.deep) =>
  cut(lens(c, a, len + 3, wid + 3), under, { seg: 99, amp: 0.6 }) + cut(lens([c[0] - 0.6, c[1] - 0.8], a, len - 1, wid - 1.5), top, { seg: 99, amp: 0.5 });
function ear(p0, p1, p2, p3, { head = 0.42, grains = 9, len = 15, wid = 8, stalk = 4.5, splay = 0.62, stalkFill = C.deep, top = C.gold, under = C.deep } = {}) {
  const line = cubic(p0, p1, p2, p3, 30);
  let out = cut(strip(line, t => stalk * (1 - 0.45 * t)), stalkFill, { seg: 99, amp: 0.5 });
  const at = t => { const i = Math.min(line.length - 2, Math.floor(t * (line.length - 1))); const a = line[i], b = line[i + 1]; return [lerp(a, b, t * (line.length - 1) - i), Math.atan2(b[1] - a[1], b[0] - a[0])]; };
  for (let g = 0; g < grains; g++) {
    const t = head + (0.97 - head) * g / grains, [p, a] = at(t), side = g % 2 ? 1 : -1, s = 1 - 0.25 * g / grains;
    const ga = a + side * splay, l = len * s;
    out += grain([p[0] + Math.cos(ga) * l * 0.42, p[1] + Math.sin(ga) * l * 0.42], ga, l, wid * s, top, under);
  }
  const [tip, ta] = at(0.999);
  out += grain([tip[0] + Math.cos(ta) * len * 0.3, tip[1] + Math.sin(ta) * len * 0.3], ta, len * 0.8, wid * 0.75, top, under);
  return out;
}
const leaf = (p0, p1, p2, p3, w = 10, fill = C.green) =>
  cut(strip(cubic(p0, p1, p2, p3, 20), t => w * Math.sin(Math.PI * (0.18 + 0.82 * t)) ** 0.7 + 0.4), fill, { seg: 99, amp: 0.7 });

function svg(w, h, body, pad) {
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="${-pad} ${-pad} ${w + pad * 2} ${h + pad * 2}" width="${w * 2}" height="${h * 2}">\n${body}</svg>\n`;
}
const icon = body => svg(200, 200, body, 22);

// ---- new helpers for these two drawings
// Turn points about a centre (radians; positive turns clockwise on screen, as y points down).
const turn = (pts, [cx, cy], a) => pts.map(([x, y]) => [cx + (x - cx) * Math.cos(a) - (y - cy) * Math.sin(a), cy + (x - cx) * Math.sin(a) + (y - cy) * Math.cos(a)]);
// An old square-holed coin (方孔錢) seen face on: a deep rim, a gold face, the square hole cut in ink.
const coin = (cx, cy, r, tilt = 0) => {
  const h = r * 0.22, n = Math.max(20, Math.round(r * 1.4));
  return cut(circle(cx, cy, r, n), C.deep, { seg: 10, amp: 0.7 }) + cut(circle(cx, cy, r - 4, n), C.gold, { seg: 10, amp: 0.6 }) +
    cut(turn(rect(cx - h, cy - h, h * 2, h * 2), [cx, cy], tilt), C.ink, { seg: 99, amp: 0.4 });
};
// The y of a sampled curve (left to right) at x, for laying straps on the lid's dome.
const yAt = (line, x) => {
  for (let i = 0; i < line.length - 1; i++) {
    const [x1, y1] = line[i], [x2, y2] = line[i + 1];
    if ((x - x1) * (x - x2) <= 0) return y1 + (y2 - y1) * ((x - x1) / ((x2 - x1) || 1));
  }
  return line[0][1];
};

// ---- the two drawings
const I = {};

// chest → a wooden harvest chest, iron-banded, its domed lid lifted and tipped back on a hoard of coins and rice
I.chest = () => {
  let s = '';
  const hinge = [176, 70], tip = -0.12, T = pts => turn(pts, hinge, tip);
  // the dark inside, seen through the gap between the lifted lid and the box
  s += cut(T([[30, 64], [170, 64], [170, 70], [30, 70]]).concat([[170, 112], [30, 112]]), C.ink);
  // a rice ear spilling out of the hoard over the left side, and the coins and grain heaped to the brim
  s += ear([52, 98], [32, 82], [8, 84], [-2, 112], { grains: 7, len: 15, wid: 8 });
  for (const [x, y, r, t] of [[68, 94, 16, -0.2], [134, 92, 16, 0.35], [101, 86, 17, 0.1]]) s += coin(x, y, r, t);
  for (const [x, y, a] of [[84, 76, -0.5], [119, 74, 0.7], [156, 94, 1.3], [118, 102, 0.3], [46, 92, 0.4]]) s += grain([x, y], a, 14, 7);
  // the lid: a dome on its own iron rim, straps over the top
  const dome = cubic([30, 54], [30, 0], [170, 0], [170, 54], 22);
  s += layered(T([[30, 64]].concat(dome, [[170, 64]])), C.deep, C.gold);
  for (const x of [56, 144]) s += cut(T(strip([[x, 62], [x, yAt(dome, x) + 1]], 11)), C.ink, { seg: 99, amp: 0.5 });
  s += layered(T([[24, 56], [176, 56], [174, 72], [26, 72]]), C.ink, C.deep, 5);
  // the box
  s += layered([[30, 112], [170, 112], [166, 184], [34, 184]], C.deep, C.gold);
  for (const y of [138, 160]) s += cut(rect(38, y, 124, 5), C.deep, { amp: 0.5 });
  for (const x of [56, 144]) s += cut(rect(x - 5.5, 116, 11, 68), C.ink, { seg: 16, amp: 0.6 });
  s += layered([[24, 104], [176, 104], [174, 122], [26, 122]], C.ink, C.deep, 5);
  // the hasp: an iron plate with a keyhole
  s += layered([[86, 114], [114, 114], [113, 148], [100, 158], [87, 148]], C.ink, C.gold, 5);
  s += cut(circle(100, 129, 5, 14), C.ink, { seg: 99, amp: 0.4 }) + cut([[97, 131], [103, 131], [104.5, 144], [95.5, 144]], C.ink, { seg: 99, amp: 0.4 });
  return icon(s);
};

// import_doc → a broker statement (a paper sheet ruled into table rows) going down into a tray under a bold arrow
I.import_doc = () => {
  let s = '';
  // the tray's back lip, behind the sheet
  s += cut([[22, 146], [178, 146], [178, 158], [22, 158]], C.ink);
  // the sheet, its corner folded, ruled into a header and table rows
  const sheet = [[42, 44], [134, 44], [158, 68], [158, 178], [42, 178]];
  s += layered(sheet, C.deep, C.paper, 5);
  s += cut([[134, 44], [158, 68], [134, 68]], C.deep, { seg: 99, amp: 0.5 }) + cut([[138, 54], [148, 64], [138, 64]], C.gold, { seg: 99, amp: 0.4 });
  s += cut(rect(56, 76, 88, 10), C.deep, { amp: 0.5 });
  for (const y of [96, 114, 132]) {
    s += cut(rect(56, y, 11, 10), C.gold, { amp: 0.4 });
    s += cut(rect(74, y + 2, 40, 6), C.deep, { amp: 0.4 });
    s += cut(rect(120, y + 2, 24, 6), C.green, { amp: 0.4 });
  }
  // the tray's front
  s += layered([[16, 150], [184, 150], [174, 190], [26, 190]], C.deep, C.gold);
  s += cut(rect(24, 150, 152, 7), C.ink, { amp: 0.5 });
  // the arrow, pointing down onto the sheet
  const arrow = [[89, -2], [111, -2], [111, 30], [134, 30], [100, 70], [66, 30], [89, 30]];
  s += cut(inset(arrow, -5), C.ink, { seg: 12 }) + cut(arrow, C.green, { seg: 12 });
  return icon(s);
};

const OUT = process.argv.slice(2);
if (!OUT.length) OUT.push(path.resolve(import.meta.dirname, '..', '..', 'chest-import', 'harvest'));
for (const dir of OUT) fs.mkdirSync(dir, { recursive: true });
for (const [name, draw] of Object.entries(I)) {
  rand = mulberry32(fnv(name));
  const text = draw();
  for (const dir of OUT) fs.writeFileSync(path.join(dir, `${name}.svg`), text);
  console.log(`${name}.svg`);
}
