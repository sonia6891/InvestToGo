// Two new doodles for the 手繪 skin, drawn with the same pen as draw.mjs (rough.js, ink outline, one yellow marker):
//   chest      → 寶箱: lid tipped open, two coins peeking over the rim. Replaces pocket and pocket_icon.
//   import_doc → 匯入文件: a table sheet sitting in an in-tray, a bold arrow coming down into it. 「券商持有資料」 only.
// The pen is ./pen.mjs (no npm install): fed draw.mjs's own shapes it reproduces the existing SVGs byte for byte.
// draw.mjs is not imported (it writes its whole set on load); its pen settings are copied below unchanged.
// Usage: node draw_chest_import.mjs [outDir …]   (default: design/3d/chest-import/sketch)
import rough from './pen.mjs'; // dependency-free; draws byte-identical to rough.js for the shapes used here
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const INK = '#1F1F1F', MARK = '#F2D16B', PAPER = '#FAF8F3';
const OUT = process.argv.length > 2 ? process.argv.slice(2) : [path.resolve(HERE, '../../chest-import/sketch')];

// ---- pen, copied from draw.mjs (same widths, roughness, bowing, hachure)
let seed = 7;
const gen = () => rough.generator();
const base = (o = {}) => ({ stroke: INK, strokeWidth: 2.6, roughness: 1.3, bowing: 1.4, seed: seed++, ...o });
const hatch = (o = {}) => base({ fill: MARK, fillStyle: 'hachure', hachureGap: 5.5, fillWeight: 1.8, hachureAngle: -41, ...o });
const paper = (o = {}) => base({ fill: PAPER, fillStyle: 'solid', ...o });
const solidMark = (o = {}) => base({ fill: MARK, fillStyle: 'solid', ...o });

function svg(w, h, shapes, pad = w === 200 ? 26 : 0) {
  const g = gen();
  const parts = [];
  for (const s of shapes) {
    for (const p of g.toPaths(s)) {
      const fill = p.fill && p.fill !== 'none' ? p.fill : 'none';
      parts.push(`<path d="${p.d}" stroke="${p.stroke}" stroke-width="${p.strokeWidth}" fill="${fill}" stroke-linecap="round" stroke-linejoin="round"/>`);
    }
  }
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="${-pad} ${-pad} ${w + pad * 2} ${h + pad * 2}" width="${w * 2}" height="${h * 2}">${parts.join('')}</svg>`;
}
const G = gen();
const L = (x1, y1, x2, y2, o) => G.line(x1, y1, x2, y2, base(o));

// rotate points about a hinge (degrees, positive lifts the left side)
const rot = (cx, cy, deg) => {
  const a = (deg * Math.PI) / 180, c = Math.cos(a), s = Math.sin(a);
  return ([x, y]) => [cx + (x - cx) * c - (y - cy) * s, cy + (x - cx) * s + (y - cy) * c].map(v => +v.toFixed(2));
};
const P = pts => pts.map(([x, y]) => `${x} ${y}`);

const icons = {};

// 寶箱 → chest, lid hinged at the back right and tipped open; two coins stand in the gap.
// Layer order: lid, coins, body — so the coins sit inside, in front of the lid and behind the front of the chest.
icons.chest = () => {
  const r = rot(168, 104, 11);
  // a/f bottom corners, b/e top of the sides, c/d the dome's control points
  const [a, b, c, d, e, f] = [[30, 104], [30, 80], [34, 44], [166, 44], [170, 80], [170, 104]].map(r);
  const lid = `M${P([a])} L${P([b])} C${P([c])} ${P([d])} ${P([e])} L${P([f])} Z`;
  const strap = x => { const [p, q] = [[x, 104], [x, 59]].map(r); return L(p[0], p[1], q[0], q[1], { strokeWidth: 1.8 }); };
  return svg(200, 200, [
    G.path(lid, paper()), strap(58), strap(142),
    // paper under each coin so the lid's edge does not show through the hatching
    G.circle(72, 92, 44, paper({ stroke: 'none' })), G.circle(72, 92, 44, hatch()), L(72, 80, 72, 102, { strokeWidth: 2 }),
    G.ellipse(117, 99, 38, 32, paper({ stroke: 'none' })), G.ellipse(117, 99, 38, 32, hatch({ hachureAngle: -60 })),
    G.rectangle(32, 104, 136, 68, paper()),
    L(58, 106, 58, 170, { strokeWidth: 1.8 }), L(142, 106, 142, 170, { strokeWidth: 1.8 }),
    G.rectangle(88, 98, 24, 28, solidMark()),
    G.circle(100, 109, 7, base({ strokeWidth: 1.8, roughness: 0.6 })), L(100, 112, 100, 119, { strokeWidth: 2 }),
  ]);
};

// 匯入文件 → a sheet with table rules, sitting in an in-tray; a bold marker arrow comes down into it.
icons.import_doc = () => {
  const arrow = [[89, 4], [111, 4], [111, 38], [127, 38], [100, 72], [73, 38], [89, 38]];
  const s = [
    G.path('M50 56 L130 56 L150 76 L150 160 L50 160 Z', paper()),
    G.path('M130 56 L130 76 L150 76', base({ strokeWidth: 1.6 })),
  ];
  for (const y of [90, 108, 126]) s.push(L(60, y, 140, y, { strokeWidth: 1.6 }));
  s.push(L(86, 84, 86, 140, { strokeWidth: 1.6 }), L(114, 84, 114, 140, { strokeWidth: 1.6 }));
  s.push(G.polygon(arrow, paper({ stroke: 'none' })), G.polygon(arrow, hatch()));
  s.push(G.path('M26 132 L58 132 L66 148 L134 148 L142 132 L174 132 L168 180 L32 180 Z', paper()));
  return svg(200, 200, s);
};

for (const dir of OUT) fs.mkdirSync(dir, { recursive: true });
for (const [name, fn] of Object.entries(icons)) {
  const s = fn();
  for (const dir of OUT) fs.writeFileSync(path.join(dir, `${name}.svg`), s);
}
console.log('ok', Object.keys(icons).join(' '), '→', OUT.join(', '));
