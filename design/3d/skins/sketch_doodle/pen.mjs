// A small, dependency-free stand-in for rough.js's generator, written for the 手繪 skin scripts.
// It follows rough.js 4.x's maths (double-stroked bowed lines, scan-line hachure, wobbly ellipses, seeded
// Park–Miller random), so a fixed seed always draws the same doodle. Covers what the skin scripts use:
// line, rectangle, polygon, circle, ellipse, path (M L H V Q C Z, absolute or relative) and toPaths.

const DEFAULTS = {
  maxRandomnessOffset: 2, roughness: 1, bowing: 1, stroke: '#000', strokeWidth: 1,
  curveTightness: 0, curveFitting: 0.95, curveStepCount: 9, fillStyle: 'hachure', fillWeight: -1,
  hachureAngle: -41, hachureGap: -1, seed: 0, disableMultiStroke: false, disableMultiStrokeFill: false,
  preserveVertices: false, fillShapeRoughnessGain: 0.8,
};
const NOS = 'none';

class Random {
  constructor(seed) { this.seed = seed; }
  next() { return this.seed ? ((2 ** 31 - 1) & (this.seed = Math.imul(48271, this.seed))) / 2 ** 31 : Math.random(); }
}
const random = o => (o.randomizer ||= new Random(o.seed || 0)).next();
const _offset = (min, max, o, gain = 1) => o.roughness * gain * (random(o) * (max - min) + min);
const _offsetOpt = (x, o, gain = 1) => _offset(-x, x, o, gain);

// ---- strokes
function _line(x1, y1, x2, y2, o, move, overlay) {
  const lengthSq = (x1 - x2) ** 2 + (y1 - y2) ** 2, length = Math.sqrt(lengthSq);
  const gain = length < 200 ? 1 : length > 500 ? 0.4 : -0.0016668 * length + 1.233334;
  let offset = o.maxRandomnessOffset || 0;
  if (offset * offset * 100 > lengthSq) offset = length / 10;
  const half = offset / 2;
  const diverge = 0.2 + random(o) * 0.2;
  let midX = (o.bowing * o.maxRandomnessOffset * (y2 - y1)) / 200;
  let midY = (o.bowing * o.maxRandomnessOffset * (x1 - x2)) / 200;
  midX = _offsetOpt(midX, o, gain);
  midY = _offsetOpt(midY, o, gain);
  const r = overlay ? () => _offsetOpt(half, o, gain) : () => _offsetOpt(offset, o, gain);
  const ops = [];
  if (move) ops.push({ op: 'move', data: [x1 + r(), y1 + r()] });
  ops.push({ op: 'bcurveTo', data: [
    midX + x1 + (x2 - x1) * diverge + r(), midY + y1 + (y2 - y1) * diverge + r(),
    midX + x1 + 2 * (x2 - x1) * diverge + r(), midY + y1 + 2 * (y2 - y1) * diverge + r(),
    x2 + r(), y2 + r(),
  ] });
  return ops;
}
function _doubleLine(x1, y1, x2, y2, o, filling = false) {
  const single = filling ? o.disableMultiStrokeFill : o.disableMultiStroke;
  const a = _line(x1, y1, x2, y2, o, true, false);
  return single ? a : a.concat(_line(x1, y1, x2, y2, o, true, true));
}
function linearPath(points, close, o) {
  const ops = [], n = points.length;
  for (let i = 0; i < n - 1; i++) ops.push(..._doubleLine(...points[i], ...points[i + 1], o));
  if (close) ops.push(..._doubleLine(...points[n - 1], ...points[0], o));
  return { type: 'path', ops };
}
function _bezierTo(x1, y1, x2, y2, x, y, cur, o) {
  const ops = [], ros = [o.maxRandomnessOffset || 1, (o.maxRandomnessOffset || 1) + 0.3];
  const iterations = o.disableMultiStroke ? 1 : 2;
  for (let i = 0; i < iterations; i++) {
    ops.push({ op: 'move', data: i === 0 ? [cur[0], cur[1]] : [cur[0] + _offsetOpt(ros[0], o), cur[1] + _offsetOpt(ros[0], o)] });
    const f = [x + _offsetOpt(ros[i], o), y + _offsetOpt(ros[i], o)];
    ops.push({ op: 'bcurveTo', data: [x1 + _offsetOpt(ros[i], o), y1 + _offsetOpt(ros[i], o), x2 + _offsetOpt(ros[i], o), y2 + _offsetOpt(ros[i], o), f[0], f[1]] });
  }
  return ops;
}

// ---- svg path data → absolute M / L / C / Z segments
function parsePath(d) {
  const toks = d.match(/[MLHVQCZmlhvqcz]|-?(?:\d+\.?\d*|\.\d+)(?:e[-+]?\d+)?/g) || [];
  const segs = [], ARGS = { M: 2, L: 2, H: 1, V: 1, Q: 4, C: 6, Z: 0 };
  let i = 0, key = '', cur = [0, 0], start = [0, 0];
  while (i < toks.length) {
    if (/[a-z]/i.test(toks[i])) key = toks[i++];
    const K = key.toUpperCase(), rel = key !== K, n = ARGS[K];
    const a = toks.slice(i, i + n).map(Number); i += n;
    const ax = v => (rel ? v + cur[0] : v), ay = v => (rel ? v + cur[1] : v);
    if (K === 'M') { cur = [ax(a[0]), ay(a[1])]; start = cur; segs.push({ key: 'M', data: cur }); key = rel ? 'l' : 'L'; }
    else if (K === 'L') { cur = [ax(a[0]), ay(a[1])]; segs.push({ key: 'L', data: cur }); }
    else if (K === 'H') { cur = [ax(a[0]), cur[1]]; segs.push({ key: 'L', data: cur }); }
    else if (K === 'V') { cur = [cur[0], ay(a[0])]; segs.push({ key: 'L', data: cur }); }
    else if (K === 'Q') {
      const qx = ax(a[0]), qy = ay(a[1]), x = ax(a[2]), y = ay(a[3]);
      segs.push({ key: 'C', data: [cur[0] + (2 * (qx - cur[0])) / 3, cur[1] + (2 * (qy - cur[1])) / 3, x + (2 * (qx - x)) / 3, y + (2 * (qy - y)) / 3, x, y] });
      cur = [x, y];
    } else if (K === 'C') {
      const p = [ax(a[0]), ay(a[1]), ax(a[2]), ay(a[3]), ax(a[4]), ay(a[5])];
      segs.push({ key: 'C', data: p }); cur = [p[4], p[5]];
    } else if (K === 'Z') { segs.push({ key: 'Z', data: [] }); cur = start; }
  }
  return segs;
}
function svgPath(d, o) {
  const ops = [];
  let first = [0, 0], cur = [0, 0];
  for (const { key, data } of parsePath(d)) {
    if (key === 'M') { cur = [...data]; first = [...data]; }
    else if (key === 'L') { ops.push(..._doubleLine(cur[0], cur[1], data[0], data[1], o)); cur = [...data]; }
    else if (key === 'C') { ops.push(..._bezierTo(...data, cur, o)); cur = [data[4], data[5]]; }
    else if (key === 'Z') { ops.push(..._doubleLine(cur[0], cur[1], first[0], first[1], o)); cur = [...first]; }
  }
  return { type: 'path', ops };
}
// outline points of a path, for the hachure fill: lines as they are, curves flattened then thinned
function pathPoints(d, distance) {
  const sets = [];
  let pts = [], cur = [0, 0], first = [0, 0];
  for (const { key, data } of parsePath(d)) {
    if (key === 'M') { if (pts.length > 1) sets.push(pts); pts = [[...data]]; cur = [...data]; first = [...data]; }
    else if (key === 'L') { pts.push([...data]); cur = [...data]; }
    else if (key === 'C') {
      const seg = [[...cur]];
      for (let t = 1; t <= 24; t++) {
        const s = t / 24, u = 1 - s;
        seg.push([0, 1].map(k => u * u * u * cur[k] + 3 * u * u * s * data[k] + 3 * u * s * s * data[2 + k] + s * s * s * data[4 + k]));
      }
      pts.push(...simplify(seg, distance).slice(1)); cur = [data[4], data[5]];
    } else if (key === 'Z') { pts.push([...first]); cur = [...first]; }
  }
  if (pts.length > 1) sets.push(pts);
  return sets;
}
function simplify(p, eps) {
  if (p.length < 3) return p;
  const [a, b] = [p[0], p[p.length - 1]];
  let best = 0, at = 0;
  for (let i = 1; i < p.length - 1; i++) {
    const len = Math.hypot(b[0] - a[0], b[1] - a[1]) || 1;
    const dist = Math.abs((b[0] - a[0]) * (a[1] - p[i][1]) - (a[0] - p[i][0]) * (b[1] - a[1])) / len;
    if (dist > best) { best = dist; at = i; }
  }
  if (best <= eps) return [a, b];
  return simplify(p.slice(0, at + 1), eps).slice(0, -1).concat(simplify(p.slice(at), eps));
}

// ---- ellipses
function ellipseParams(w, h, o) {
  const psq = Math.sqrt(Math.PI * 2 * Math.sqrt(((w / 2) ** 2 + (h / 2) ** 2) / 2));
  const steps = Math.ceil(Math.max(o.curveStepCount, (o.curveStepCount / Math.sqrt(200)) * psq));
  const increment = (Math.PI * 2) / steps;
  let rx = Math.abs(w / 2), ry = Math.abs(h / 2);
  const fit = 1 - o.curveFitting;
  rx += _offsetOpt(rx * fit, o);
  ry += _offsetOpt(ry * fit, o);
  return { increment, rx, ry };
}
function ellipsePoints(inc, cx, cy, rx, ry, offset, overlap, o) {
  const core = [], all = [];
  const rad = _offsetOpt(0.5, o) - Math.PI / 2;
  const at = (k, a) => [_offsetOpt(offset, o) + cx + k * rx * Math.cos(a), _offsetOpt(offset, o) + cy + k * ry * Math.sin(a)];
  all.push(at(0.9, rad - inc));
  const end = Math.PI * 2 + rad - 0.01;
  for (let a = rad; a < end; a += inc) { const p = at(1, a); core.push(p); all.push(p); }
  all.push(at(1, rad + Math.PI * 2 + overlap * 0.5), at(0.98, rad + overlap), at(0.9, rad + overlap * 0.5));
  return [all, core];
}
function curveOps(points, o) {
  const ops = [], s = 1 - o.curveTightness, p = points;
  ops.push({ op: 'move', data: [p[1][0], p[1][1]] });
  for (let i = 1; i + 2 < p.length; i++) {
    ops.push({ op: 'bcurveTo', data: [
      p[i][0] + (s * p[i + 1][0] - s * p[i - 1][0]) / 6, p[i][1] + (s * p[i + 1][1] - s * p[i - 1][1]) / 6,
      p[i + 1][0] + (s * p[i][0] - s * p[i + 2][0]) / 6, p[i + 1][1] + (s * p[i][1] - s * p[i + 2][1]) / 6,
      p[i + 1][0], p[i + 1][1],
    ] });
  }
  return ops;
}
function ellipseWithParams(x, y, o, ep) {
  const [ap1, cp1] = ellipsePoints(ep.increment, x, y, ep.rx, ep.ry, 1, ep.increment * _offset(0.1, _offset(0.4, 1, o), o), o);
  let ops = curveOps(ap1, o);
  if (!o.disableMultiStroke && o.roughness !== 0) {
    const [ap2] = ellipsePoints(ep.increment, x, y, ep.rx, ep.ry, 1.5, 0, o);
    ops = ops.concat(curveOps(ap2, o));
  }
  return { estimatedPoints: cp1, opset: { type: 'path', ops } };
}

// ---- fills
function solidFillPolygon(list, o) {
  const ops = [], off = o.maxRandomnessOffset || 0;
  for (const pts of list) {
    if (pts.length <= 2) continue;
    ops.push({ op: 'move', data: [pts[0][0] + _offsetOpt(off, o), pts[0][1] + _offsetOpt(off, o)] });
    for (let i = 1; i < pts.length; i++) ops.push({ op: 'lineTo', data: [pts[i][0] + _offsetOpt(off, o), pts[i][1] + _offsetOpt(off, o)] });
  }
  return { type: 'fillPath', ops };
}
function rotatePoints(points, deg) {
  const a = (Math.PI / 180) * deg, c = Math.cos(a), s = Math.sin(a);
  for (const p of points) { const [x, y] = p; p[0] = x * c - y * s; p[1] = x * s + y * c; }
}
// scan-line hachure, as rough.js / hachure-fill: rotate the shape, cut it with horizontal lines, rotate back
function straightHachureLines(polygons, gap, step) {
  const edges = [], lines = [];
  for (const poly of polygons) {
    const v = [...poly];
    if (v[0][0] !== v[v.length - 1][0] || v[0][1] !== v[v.length - 1][1]) v.push([v[0][0], v[0][1]]);
    if (v.length <= 2) continue;
    for (let i = 0; i < v.length - 1; i++) {
      const [p1, p2] = [v[i], v[i + 1]];
      if (p1[1] === p2[1]) continue;
      const ymin = Math.min(p1[1], p2[1]);
      edges.push({ ymin, ymax: Math.max(p1[1], p2[1]), x: ymin === p1[1] ? p1[0] : p2[0], islope: (p2[0] - p1[0]) / (p2[1] - p1[1]) });
    }
  }
  edges.sort((a, b) => a.ymin - b.ymin || a.x - b.x || Math.sign(a.ymax - b.ymax));
  if (!edges.length) return lines;
  let active = [], y = edges[0].ymin, it = 0;
  while (active.length || edges.length) {
    let ix = -1;
    for (let i = 0; i < edges.length && edges[i].ymin <= y; i++) ix = i;
    for (const edge of edges.splice(0, ix + 1)) active.push(edge);
    active = active.filter(e => e.ymax > y).sort((a, b) => Math.sign(a.x - b.x));
    if ((step !== 1 || it % gap === 0) && active.length > 1) {
      for (let i = 0; i + 1 < active.length; i += 2) lines.push([[Math.round(active[i].x), y], [Math.round(active[i + 1].x), y]]);
    }
    y += step;
    for (const e of active) e.x += step * e.islope;
    it++;
  }
  return lines;
}
function hachureFill(list, o) {
  const angle = o.hachureAngle + 90;
  let gap = o.hachureGap < 0 ? o.strokeWidth * 4 : o.hachureGap;
  gap = Math.round(Math.max(gap, 0.1));
  const step = o.roughness >= 1 && random(o) > 0.7 ? gap : 1;
  const polys = list.map(p => p.map(q => [q[0], q[1]]));
  for (const p of polys) rotatePoints(p, angle);
  const lines = straightHachureLines(polys, gap, step);
  rotatePoints(lines.flat(), -angle);
  const ops = [];
  for (const [[x1, y1], [x2, y2]] of lines) ops.push(..._doubleLine(x1, y1, x2, y2, o, true));
  return { type: 'fillSketch', ops };
}
const patternFill = (list, o) => (o.fillStyle === 'solid' ? solidFillPolygon(list, o) : hachureFill(list, o));

// ---- generator, same surface as rough.generator()
class Generator {
  _o(options) { return { ...DEFAULTS, ...options }; }
  _d(shape, sets, options) { return { shape, sets, options }; }
  line(x1, y1, x2, y2, options) { const o = this._o(options); return this._d('line', [{ type: 'path', ops: _doubleLine(x1, y1, x2, y2, o) }], o); }
  rectangle(x, y, w, h, options) { return this.polygon([[x, y], [x + w, y], [x + w, y + h], [x, y + h]], options, 'rectangle'); }
  polygon(points, options, shape = 'polygon') {
    const o = this._o(options), sets = [], outline = linearPath(points, true, o);
    if (o.fill) sets.push(patternFill([points], o));
    if (o.stroke !== NOS) sets.push(outline);
    return this._d(shape, sets, o);
  }
  circle(x, y, d, options) { return this.ellipse(x, y, d, d, options, 'circle'); }
  ellipse(x, y, w, h, options, shape = 'ellipse') {
    const o = this._o(options), sets = [], ep = ellipseParams(w, h, o), res = ellipseWithParams(x, y, o, ep);
    if (o.fill) {
      if (o.fillStyle === 'solid') { const s = ellipseWithParams(x, y, o, ep).opset; s.type = 'fillPath'; sets.push(s); }
      else sets.push(hachureFill([res.estimatedPoints], o));
    }
    if (o.stroke !== NOS) sets.push(res.opset);
    return this._d(shape, sets, o);
  }
  path(d, options) {
    const o = this._o(options), sets = [];
    const pts = pathPoints(d, (1 + o.roughness) / 2), outline = svgPath(d, o);
    if (o.fill && o.fill !== 'transparent' && o.fill !== NOS) {
      if (o.fillStyle === 'solid' && pts.length === 1) {
        const f = svgPath(d, { ...o, disableMultiStroke: true, roughness: o.roughness ? o.roughness + o.fillShapeRoughnessGain : 0 });
        sets.push({ type: 'fillPath', ops: f.ops.filter((op, i) => i === 0 || op.op !== 'move') });
      } else sets.push(patternFill(pts, o));
    }
    if (o.stroke !== NOS) sets.push(outline);
    return this._d('path', sets, o);
  }
  opsToPath(set) {
    let s = '';
    for (const { op, data: d } of set.ops) {
      if (op === 'move') s += `M${d[0]} ${d[1]} `;
      else if (op === 'bcurveTo') s += `C${d[0]} ${d[1]}, ${d[2]} ${d[3]}, ${d[4]} ${d[5]} `;
      else if (op === 'lineTo') s += `L${d[0]} ${d[1]} `;
    }
    return s.trim();
  }
  toPaths(drawable) {
    const o = drawable.options;
    return drawable.sets.map(set => {
      const d = this.opsToPath(set);
      if (set.type === 'fillPath') return { d, stroke: NOS, strokeWidth: 0, fill: o.fill || NOS };
      if (set.type === 'fillSketch') return { d, stroke: o.fill || NOS, strokeWidth: o.fillWeight < 0 ? o.strokeWidth / 2 : o.fillWeight, fill: NOS };
      return { d, stroke: o.stroke, strokeWidth: o.strokeWidth, fill: NOS };
    });
  }
}

export default { generator: () => new Generator() };
