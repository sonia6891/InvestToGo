# 存股獸 — block-toy treasure chest (怪獸's hoard) and import document (券商持有資料), same look as build_blocks.py
# Run: blender -b --factory-startup --python build_chest_import.py -- [blackgold|voxel] [chest|chest_icon|import_doc|all]
# Writes design/3d/chest-import/<skin>/{chest,chest_icon,import_doc}.png (transparent; the drawing is framed in the
# middle of its square by the camera). Helpers, materials, lights, world and render settings are copied from
# build_blocks.py so the pictures sit with calc / bell / crown; the voxel skin is the same swap as its `skinall` mode.
import bpy, bmesh, math, os, sys, time
from mathutils import Vector

HERE = os.path.dirname(os.path.abspath(__file__))
ARGS = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
SKIN = ARGS[0] if len(ARGS) > 0 else "blackgold"
WHAT = ARGS[1] if len(ARGS) > 1 else "all"
SAMPLES = int(os.environ.get("ETF_SAMPLES", "96"))
PAGE = (0.0056, 0.0056, 0.0070)  # #111114 in linear
OUTDIR = os.path.join(HERE, "chest-import", SKIN); os.makedirs(OUTDIR, exist_ok=True)

bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene

# ---------- materials (build_blocks.py) ----------
def new_mat(name):
    m = bpy.data.materials.new(name)
    try: m.use_nodes = True
    except Exception: pass
    return m

def principled(name, color, metallic=0.0, rough=0.5, coat=0.0):
    m = new_mat(name)
    b = next(n for n in m.node_tree.nodes if n.type == "BSDF_PRINCIPLED")
    for k, v in {"Base Color": (*color, 1), "Metallic": metallic, "Roughness": rough, "Coat Weight": coat, "Specular IOR Level": 0.25 if rough > 0.5 else 0.5}.items():
        if k in b.inputs: b.inputs[k].default_value = v
    return m

GOLD = principled("Gold", (1.0, 0.60, 0.07), metallic=0.25, rough=0.62)  # matte painted gold
BLACK = principled("MatteBlack", (0.04, 0.04, 0.045), rough=0.9)
WHITE = principled("White", (0.85, 0.83, 0.80), rough=0.5)

# ---------- block helpers (build_blocks.py) ----------
def finish(me, mat, col, name, bevel=0.07, segs=5):
    for p in me.polygons: p.use_smooth = True
    me.materials.append(mat)
    o = bpy.data.objects.new(name, me); col.objects.link(o)
    bv = o.modifiers.new("Bevel", "BEVEL"); bv.width = bevel; bv.segments = segs; bv.limit_method = "ANGLE"
    try: bv.harden_normals = True
    except Exception: pass
    return o

def box(name, x0, x1, y0, y1, depth, mat, col, gap=0.025):
    """Block in the XY plane (Y up), extruded along Z (toward camera = +Z)."""
    me = bpy.data.meshes.new(name); bm = bmesh.new()
    bmesh.ops.create_cube(bm, size=1.0)
    for v in bm.verts:
        v.co.x = (x0 + gap) + (v.co.x + 0.5) * ((x1 - gap) - (x0 + gap))
        v.co.y = (y0 + gap) + (v.co.y + 0.5) * ((y1 - gap) - (y0 + gap))
        v.co.z = (v.co.z) * depth
    bm.to_mesh(me); bm.free()
    return finish(me, mat, col, name)

def cyl(name, r, depth, mat, col, segs=96, bevel=0.04):
    me = bpy.data.meshes.new(name); bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, segments=segs, radius1=r, radius2=r, depth=depth)
    bm.to_mesh(me); bm.free()
    return finish(me, mat, col, name, bevel=bevel, segs=4)

def sphere(name, r, mat, col, loc):
    me = bpy.data.meshes.new(name); bm = bmesh.new()
    bmesh.ops.create_uvsphere(bm, u_segments=48, v_segments=24, radius=r)
    bm.to_mesh(me); bm.free()
    for p in me.polygons: p.use_smooth = True
    me.materials.append(mat)
    o = bpy.data.objects.new(name, me); col.objects.link(o); o.location = loc; return o

def group(name, col, children):
    g = bpy.data.objects.new(name, None); col.objects.link(g)
    for c in children: c.parent = g
    return g

def coin(name, r, col, loc, rot, mat=GOLD):
    c = cyl(name, r, 0.16, mat, col, bevel=0.05)
    ring = cyl(name + "_in", r * 0.66, 0.22, mat, col, bevel=0.05)
    ring.parent = c
    c.location = loc; c.rotation_euler = tuple(math.radians(v) for v in rot)
    return c

def slab2d(name, pts, depth, bevel, mat, col):
    cu = bpy.data.curves.new(name, "CURVE"); cu.dimensions = "2D"; cu.fill_mode = "BOTH"
    cu.extrude = depth / 2 - bevel; cu.bevel_depth = bevel; cu.bevel_resolution = 8
    cu.resolution_u = 2
    sp_ = cu.splines.new("POLY"); sp_.points.add(len(pts) - 1)
    for i, (x, y) in enumerate(pts): sp_.points[i].co = (x, y, 0, 1)
    sp_.use_cyclic_u = True
    tmp = bpy.data.objects.new(name + "_tmp", cu); col.objects.link(tmp)
    dg_ = bpy.context.evaluated_depsgraph_get()
    me = bpy.data.meshes.new_from_object(tmp.evaluated_get(dg_)); me.name = name
    bpy.data.objects.remove(tmp); bpy.data.curves.remove(cu)
    for p_ in me.polygons: p_.use_smooth = True
    try: me.set_sharp_from_angle(angle=math.radians(60))
    except Exception: pass
    me.materials.append(mat)
    o = bpy.data.objects.new(name, me); col.objects.link(o); return o

def pill_box(name, x0, x1, y0, y1, depth, mat, col, bevel=0.08):
    r_ = min(x1 - x0, y1 - y0) / 2
    pts = []
    for cx_, cy_, a0 in ((x1 - r_, y1 - r_, 0), (x0 + r_, y1 - r_, 90), (x0 + r_, y0 + r_, 180), (x1 - r_, y0 + r_, 270)):
        pts += [(cx_ + r_ * math.cos(math.radians(a0 + k * 10)), cy_ + r_ * math.sin(math.radians(a0 + k * 10))) for k in range(10)]
    return slab2d(name, pts, depth, bevel, mat, col)

def round_rect(name, x0, x1, y0, y1, rad, depth, mat, col, bevel=0.08):
    pts = []
    for cx_, cy_, a0 in ((x1 - rad, y1 - rad, 0), (x0 + rad, y1 - rad, 90), (x0 + rad, y0 + rad, 180), (x1 - rad, y0 + rad, 270)):
        pts += [(cx_ + rad * math.cos(math.radians(a0 + k * 10)), cy_ + rad * math.sin(math.radians(a0 + k * 10))) for k in range(10)]
    return slab2d(name, pts, depth, bevel, mat, col)

def ring2d(name, r0, r1, depth, mat, col, bevel=0.08):
    me_o = slab2d(name, [(r1 * math.cos(math.radians(a_)), r1 * math.sin(math.radians(a_))) for a_ in range(0, 360, 4)], depth, bevel, mat, col)
    cut = slab2d(name + "_cut", [(r0 * math.cos(math.radians(a_)), r0 * math.sin(math.radians(a_))) for a_ in range(0, 360, 4)], depth * 3, 0.0, mat, col)
    bo = me_o.modifiers.new("Hole", "BOOLEAN"); bo.object = cut; bo.operation = "DIFFERENCE"
    cut.hide_render = True; cut.hide_viewport = True
    return me_o

R = math.radians

# ---------- (a)/(b) treasure chest: black body, gold rim, corner caps and lock; lid swung up over a heap of gold ----------
colch = bpy.data.collections.new("Chest"); scene.collection.children.link(colch)
HW, YB, YT, HD = 1.25, -1.0, 0.22, 0.75       # body half-width, bottom, top, half-depth
PR = 0.1 if SKIN == "voxel" else 0.06         # how far gold trim stands proud of the black (voxels snap ~0.04 either way)
body = round_rect("ChestBody", -HW, HW, YB, YT, 0.14, 2 * HD, BLACK, colch, bevel=0.11)
heap = round_rect("ChestHeap", -HW + 0.2, HW - 0.2, YT - 0.2, YT + 0.14, 0.1, 2 * HD - 0.4, GOLD, colch, bevel=0.07)
rim = round_rect("BodyRim", -HW - PR, HW + PR, YT - 0.24, YT + 0.04, 0.08, 2 * HD + 2 * PR, GOLD, colch, bevel=0.07)
caps = [round_rect("Cap%d" % i, sx * HW - 0.3 if sx > 0 else -HW - PR, sx * HW + PR if sx > 0 else -HW + 0.3,
                   YB - PR, YB + 0.34, 0.1, 2 * HD + 2 * PR + 0.02, GOLD, colch, bevel=0.08) for i, sx in enumerate((-1, 1))]
lock = round_rect("Lock", -0.34, 0.34, -0.66, YT - 0.08, 0.16, 0.3, GOLD, colch, bevel=0.09); lock.location = (0, 0, HD + PR - 0.04)
KZ = HD + PR + 0.1
key_o = cyl("KeyHole", 0.1, 0.16, BLACK, colch, bevel=0.03); key_o.location = (0, -0.22, KZ)
key_s = round_rect("KeySlot", -0.05, 0.05, -0.46, -0.22, 0.045, 0.16, BLACK, colch, bevel=0.03); key_s.location = (0, 0, KZ)

# coins standing in the heap, peeking out under the lid
peek = [coin("Peek0", 0.44, colch, (-0.4, YT + 0.42, 0.05), (6, -8, 12)),
        coin("Peek1", 0.38, colch, (0.4, YT + 0.35, 0.22), (-4, 12, -16)),
        coin("Peek2", 0.30, colch, (0.0, YT + 0.38, -0.35), (-8, 4, 4), BLACK)]

# lid: a barrel (D profile) hinged on the back top edge, swung up; a gold lip frames its black underside
def dprof(hw, wall, rv, base=0.0, n=28):
    pts = [(hw, base), (hw, wall)]
    pts += [(hw * math.cos(math.pi * k / n), wall + rv * math.sin(math.pi * k / n)) for k in range(1, n)]
    return pts + [(-hw, wall), (-hw, base)]
hinge = bpy.data.objects.new("LidHinge", None); colch.objects.link(hinge); hinge.location = (0, YT, -HD)
LID_W = 2 * HW
lid = slab2d("Lid", dprof(HD, 0.12, 0.5), LID_W, 0.1, BLACK, colch)
lid_bands = [slab2d("LidBand%d" % i, dprof(HD + PR, 0.12, 0.5 + PR, -0.02), 0.32, 0.07, GOLD, colch) for i in range(2)]
lid_rim = slab2d("LidRim", [(HD + PR, -0.02), (HD + PR, 0.22), (-HD - PR, 0.22), (-HD - PR, -0.02)], LID_W + 2 * PR, 0.07, GOLD, colch)
for o, x in [(lid, 0.0), (lid_bands[0], -0.74), (lid_bands[1], 0.74)]:
    o.parent = hinge; o.rotation_euler = (0, R(90), 0); o.location = (x, 0, HD)
lid_rim.parent = hinge; lid_rim.rotation_euler = (0, R(90), 0); lid_rim.location = (0, 0, HD)
# black underside panel, proud of the lip so the opened lid reads as a dark lid with a gold edge
panel = round_rect("LidPanel", -HW + 0.18, HW - 0.18, 0.2, 2 * HD - 0.2, 0.1, 0.1, BLACK, colch, bevel=0.04)
panel.parent = hinge; panel.rotation_euler = (R(90), 0, 0); panel.location = (0, -0.04 - PR, 0)
hinge.rotation_euler = (R(-50), 0, 0)

# loose coins for the big picture only
loose = [coin("LooseA", 0.4, colch, (-1.8, -0.62, 0.75), (-8, 26, 18)),
         coin("LooseB", 0.40, colch, (1.25, 2.1, 0.1), (22, -30, -18)),
         coin("LooseC", 0.28, colch, (-1.0, 2.25, 0.0), (-18, 36, 14), BLACK)]
chest = group("ChestGroup", colch, [body, heap, rim, *caps, lock, key_o, key_s, *peek, hinge, *loose])
chest.rotation_euler = (R(14), R(-24), R(-3))
COINS = {o.name for c in peek + loose for o in [c] + list(c.children)}

# ---------- (c) import document: cream sheet with table rows beside a bold gold arrow, both dropping into a black tray ----------
coldoc = bpy.data.collections.new("ImportDoc"); scene.collection.children.link(coldoc)
SX0, SX1, SY0, SY1 = -1.3, 0.3, -1.0, 1.35
sheet = round_rect("Sheet", SX0, SX1, SY0, SY1, 0.13, 0.18, WHITE, coldoc, bevel=0.06)
RD = 0.14 if SKIN == "voxel" else 0.12        # row thickness off the sheet
rows = [pill_box("RowHead", SX0 + 0.18, SX1 - 0.18, 0.92, 1.16, RD, GOLD, coldoc, bevel=0.05)]
for i, y in enumerate((0.58, 0.24, -0.1)):
    rows.append(pill_box("RowKey%d" % i, SX0 + 0.18, SX0 + 0.54, y - 0.11, y + 0.11, RD, BLACK, coldoc, bevel=0.05))
    rows.append(pill_box("RowVal%d" % i, SX0 + 0.68, SX1 - 0.18, y - 0.11, y + 0.11, RD, GOLD if i != 1 else BLACK, coldoc, bevel=0.05))
for o in rows: o.location.z = 0.1
tray = round_rect("Tray", -1.62, 1.9, -1.5, -0.74, 0.14, 1.5, BLACK, coldoc, bevel=0.1)
tray_lip = pill_box("TrayLip", -1.3, 1.58, -1.04, -0.88, 0.14, GOLD, coldoc, bevel=0.05); tray_lip.location.z = 0.75 + PR * 0.5
AX, AT, AB, SW, HWD, HL = 1.2, 1.5, -0.82, 0.27, 0.6, 0.78  # arrow x, top, tip, shaft half-width, head half-width, head length
arrow_pts = [(AX - SW, AT), (AX - SW, AB + HL), (AX - HWD, AB + HL), (AX, AB), (AX + HWD, AB + HL), (AX + SW, AB + HL), (AX + SW, AT)]
dense = []
for i, a_ in enumerate(arrow_pts):
    b_ = arrow_pts[(i + 1) % len(arrow_pts)]
    dense += [(a_[0] + (b_[0] - a_[0]) * k / 6, a_[1] + (b_[1] - a_[1]) * k / 6) for k in range(6)]
arrow = slab2d("Arrow", dense, 0.5, 0.13, GOLD, coldoc); arrow.location.z = 0.2
doc = group("DocGroup", coldoc, [sheet, tray, tray_lip, arrow])
for o in rows: o.parent = sheet
sheet.rotation_euler = (R(-6), 0, 0)
doc.rotation_euler = (R(14), R(-24), R(-3))

# ---------- skin: voxel swaps the three materials and voxelises (build_blocks.py `skinall`) ----------
if SKIN == "voxel":
    MAP = {"MatteBlack": principled("V_Yellow", (1.0, 0.75, 0.05), rough=0.7), "Gold": principled("V_Pink", (1.0, 0.18, 0.45), rough=0.7),
           "White": principled("V_Cyan", (0.24, 0.88, 1.0), rough=0.7)}
    for me in bpy.data.meshes:
        for i, m in enumerate(me.materials):
            if m and m.name in MAP: me.materials[i] = MAP[m.name]
    bpy.context.view_layer.update()
    for o in bpy.data.objects:
        if o.type != "MESH": continue
        d = max(o.dimensions) or 1.0
        rm = o.modifiers.new("Vox", "REMESH"); rm.mode = "BLOCKS"; rm.scale = 0.95; rm.use_remove_disconnected = False
        rm.octree_depth = max(3, min(7, round(math.log2(d / 0.09))))
        if o.name in COINS: rm.octree_depth = max(rm.octree_depth, 4)  # a coin needs ~16 blocks across to stay round
        bv = o.modifiers.new("VoxBev", "BEVEL"); bv.width = 0.01; bv.segments = 2

# ---------- light, world, camera (build_blocks.py) ----------
def area(name, loc, energy, size, color=(1, 1, 1)):
    l = bpy.data.lights.new(name, "AREA"); l.energy = energy; l.size = size; l.color = color
    o = bpy.data.objects.new(name, l); scene.collection.objects.link(o); o.location = loc
    o.rotation_euler = (Vector((0, 0.5, 0)) - Vector(loc)).to_track_quat("-Z", "Y").to_euler()
area("Key", (-4, 8, 6), 1300, 7)
area("Fill", (6, -1, 5), 260, 6, (0.9, 0.93, 1.0))
area("Rim", (3, 5, -5), 250, 4, (1.0, 0.95, 0.9))

world = bpy.data.worlds.new("W"); scene.world = world
try: world.use_nodes = True
except Exception: pass
wn = world.node_tree
for n in list(wn.nodes):
    if n.type != "OUTPUT_WORLD": wn.nodes.remove(n)
wout = next(n for n in wn.nodes if n.type == "OUTPUT_WORLD")
lp = wn.nodes.new("ShaderNodeLightPath")
bg_cam = wn.nodes.new("ShaderNodeBackground"); bg_cam.inputs["Color"].default_value = (*PAGE, 1)
bg_lit = wn.nodes.new("ShaderNodeBackground"); bg_lit.inputs["Color"].default_value = (0.35, 0.33, 0.31, 1)
mix = wn.nodes.new("ShaderNodeMixShader")
wn.links.new(lp.outputs["Is Camera Ray"], mix.inputs[0])
wn.links.new(bg_lit.outputs[0], mix.inputs[1]); wn.links.new(bg_cam.outputs[0], mix.inputs[2])
wn.links.new(mix.outputs[0], wout.inputs[0])

cam_d = bpy.data.cameras.new("Cam"); cam_d.type = "ORTHO"; cam_d.ortho_scale = 3.9
cam = bpy.data.objects.new("Cam", cam_d); scene.collection.objects.link(cam); scene.camera = cam
cam.location = (0, 0.1, 20); cam.rotation_euler = (0, 0, 0)

r = scene.render
r.engine = "CYCLES"; r.film_transparent = True
scene.cycles.samples = SAMPLES; scene.cycles.use_denoising = True
scene.view_settings.view_transform = "Standard"
try:
    prefs = bpy.context.preferences.addons["cycles"].preferences
    for t in ("OPTIX", "CUDA", "HIP", "ONEAPI"):
        try:
            prefs.compute_device_type = t; prefs.get_devices()
            if any(d.type != "CPU" for d in prefs.devices):
                for d in prefs.devices: d.use = True
                scene.cycles.device = "GPU"; break
        except Exception: continue
except Exception as e:
    print("gpu", e)

COLS = (colch, coldoc)

def frame(col, fill):
    """Point the ortho camera at the middle of what `col` renders and size it so that fills `fill` of the square."""
    bpy.context.view_layer.update()
    dg = bpy.context.evaluated_depsgraph_get()
    xs, ys = [], []
    for o in col.all_objects:
        if o.type != "MESH" or o.hide_render or any(p.hide_render for p in iter_parents(o)): continue
        ev = o.evaluated_get(dg); me = ev.to_mesh()
        mw = ev.matrix_world
        for v in me.vertices:
            w = mw @ v.co; xs.append(w.x); ys.append(w.y)
        ev.to_mesh_clear()
    x0, x1, y0, y1 = min(xs), max(xs), min(ys), max(ys)
    cam.location = ((x0 + x1) / 2, (y0 + y1) / 2, 20)
    cam_d.ortho_scale = max(x1 - x0, y1 - y0) / fill

def iter_parents(o):
    while o.parent is not None:
        o = o.parent; yield o

def shoot(tag, show, path, size, fill):
    for c in COLS: c.hide_render = c is not show
    r.resolution_x = r.resolution_y = size
    frame(show, fill)
    r.filepath = path; t0 = time.time()
    bpy.ops.render.render(write_still=True)
    print("RENDERED", SKIN, tag, path, "%.1fs" % (time.time() - t0), flush=True)

def set_loose(visible):
    for c in loose:
        for o in [c] + list(c.children): o.hide_render = not visible

FILL = {"chest": 0.86, "chest_icon": 0.80, "import_doc": 0.76}
if WHAT in ("chest", "all"):
    set_loose(True); shoot("chest", colch, os.path.join(OUTDIR, "chest.png"), 1080, FILL["chest"])
if WHAT in ("chest_icon", "all"):
    set_loose(False); shoot("chest_icon", colch, os.path.join(OUTDIR, "chest_icon.png"), 720, FILL["chest_icon"])
if WHAT in ("import_doc", "all"):
    shoot("import_doc", coldoc, os.path.join(OUTDIR, "import_doc.png"), 720, FILL["import_doc"])
if os.environ.get("ETF_SAVE"):
    bpy.ops.wm.save_as_mainfile(filepath=os.path.join(HERE, "chest-import", "chest_import_%s.blend" % SKIN))
