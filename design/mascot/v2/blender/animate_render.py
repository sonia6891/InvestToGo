"""存股獸 v2: key a few gentle clips on the Meshy rig, render them (做法一) and export them as GLBs (做法二).

blender -b -P animate_render.py -- <rigged.glb> <outdir> [render|export|both] [all|clip,clip,...]
blender -b -P animate_render.py -- <rigged.glb> <outdir> combined [all|clip,...]
blender -b -P animate_render.py -- <rigged.glb> <outdir> usdz [all|clip,...]
    the iPhone's file: <outdir>/mascot.usdz, every clip end to end on one timeline, plus mascot-clips.json
    one GLB, <outdir>/mascot-all.glb, every clip a separately named animation, textures downscaled (MASCOT_TEX,
    default 1024; the colour map MASCOT_TEX_BASE, default 2048), plain glTF (no Draco / meshopt) for the real-time
    preview (realtime/lobby3d.html) and for Filament / iOS converters.

Motions keep the limbs near their rest pose: the chibi's auto-rig deforms badly at large angles (2026-12-05),
so the clips lean on the hips, spine and head, and turn the whole body to show it is solid.
"""
import bpy, sys, math, os
from mathutils import Matrix, Quaternion, Vector

argv = sys.argv[sys.argv.index("--") + 1:]
SRC, OUT = os.path.abspath(argv[0]), os.path.abspath(argv[1])
MODE = argv[2] if len(argv) > 2 else "both"
ONLY = set(argv[3].split(",")) if len(argv) > 3 and argv[3] != "all" else None
FPS = 30
SIZE = int(os.environ.get("MASCOT_SIZE", 720))  # 1024 for the app's frames, cropped and scaled by app_clips.py
D = math.radians
AX = {"x": Vector((1, 0, 0)), "y": Vector((0, 1, 0)), "z": Vector((0, 0, 1))}  # world axes: x side, y front-back, z up
ROT = Matrix.Identity(3)  # world to armature space, set by load()
os.makedirs(OUT, exist_ok=True)


def load():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=SRC)
    for o in list(bpy.data.objects):  # Meshy adds a helper sphere next to the rig
        if o.type == "MESH" and o.name.startswith("Icosphere"):
            bpy.data.objects.remove(o)
    for a in list(bpy.data.actions):
        bpy.data.actions.remove(a)
    arm = [o for o in bpy.data.objects if o.type == "ARMATURE"][0]
    arm.animation_data_clear()
    arm.animation_data_create()
    bpy.context.scene.render.fps = FPS
    for pb in arm.pose.bones:
        pb.rotation_mode = "QUATERNION"
    # Meshy's armature lines up with the world; Tripo's own export hangs it under a node turned 90 degrees about Z,
    # so a world axis has to be carried into the armature's frame before it means the same thing there.
    global ROT
    bpy.context.view_layer.update()
    ROT = arm.matrix_world.to_3x3().normalized().inverted()
    return arm


def to_arm(v):
    return (ROT @ v).normalized()


def height(arm):
    """Model height in armature space: the mesh's world height over the armature's scale (bone tails are useless,
    Meshy points some of them hundreds of units away)."""
    zs = [(o.matrix_world @ Vector(c)).z for o in bpy.data.objects if o.type == "MESH" for c in o.bound_box]
    return (max(zs) - min(zs)) / arm.matrix_world.to_scale().z


def own_axis(bone):
    """The bone's rest direction in armature space: turning about it twists the bone along its length."""
    return (bone.matrix_local.to_3x3() @ Vector((0, 1, 0))).normalized()


def short(name):
    """Tripo's own rig uses Mixamo names ("mixamorig:RightArm"); Meshy's has the bare name. The clips use the bare one."""
    return name.split(":")[-1]


def bone(arm, name):
    return next(pb for pb in arm.pose.bones if short(pb.name) == name)


def plant(arm, drop):
    """Bend both legs so the soles stay on the floor while the hips sink by `drop` (a share of the height).

    使用者 2026-12-07 (reviewers): the hips bobbed down and took the feet with them, so the mascot sank into its
    pedestal. Two-bone solve in the side view (the front-back / up plane, where turning about the side axis acts),
    from each leg's real rest shape: Meshy splays the thighs and leans the shins back, Tripo's legs hang straight.
    The thigh turns by -a, the shin by a + b (so b in all), the foot by -b to stay flat."""
    if drop <= 0:
        return {}
    lift = drop * height(arm)
    up_axis, fwd_axis = to_arm(AX["z"]), to_arm(AX["y"])

    def side_view(v):
        return Vector((v.dot(fwd_axis), v.dot(up_axis)))

    out = {}
    for side in ("Left", "Right"):
        hip, knee, ankle = (bone(arm, side + n).bone.head_local for n in ("UpLeg", "Leg", "Foot"))
        t, sh = side_view(knee - hip), side_view(ankle - knee)
        goal = t + sh + Vector((0, lift))  # the ankle, seen from the sinking hip, comes up by the drop
        l1, l2, d = t.length, sh.length, min(goal.length, t.length + sh.length - 1e-6)
        base = math.atan2(goal.y, goal.x)
        spread = math.acos(max(-1.0, min(1.0, (l1 * l1 + d * d - l2 * l2) / (2 * l1 * d))))
        rest_t, rest_s = math.atan2(t.y, t.x), math.atan2(sh.y, sh.x)
        best = None
        for th in (base + spread, base - spread):  # the two knee solutions; keep the one nearer the rest pose
            k = Vector((math.cos(th), math.sin(th))) * l1
            ts = math.atan2(goal.y - k.y, goal.x - k.x)
            a = math.remainder(rest_t - th, 2 * math.pi)
            b = math.remainder(ts - rest_s, 2 * math.pi)
            if best is None or abs(a) + abs(b) < abs(best[0]) + abs(best[1]):
                best = (a, b)
        a, b = (math.degrees(x) for x in best)
        # the side axis is world x; armature-space turning about it matches the sign of the side-view angles
        out.update({f"{side}UpLeg": [("x", -a)], f"{side}Leg": [("x", a + b)], f"{side}Foot": [("x", -b)]})
    return out


def key(arm, f, pose, hips=(0, 0, 0), turn=0.0):
    """pose: {bone: [(axis, deg), ...]}: "x"/"y"/"z" world axes, "own" the bone's length, a Vector an armature-space axis;
    hips: offset as a share of the height (world axes); turn: degrees about Z."""
    h = height(arm)
    if hips[2] < 0:  # sinking: the knees take it, the feet stay put
        pose = merge(pose, plant(arm, -hips[2]))
    for pb in arm.pose.bones:
        m = pb.bone.matrix_local.to_quaternion()
        q = Quaternion()
        for ax, deg in pose.get(short(pb.name), []):
            # "own": about the bone's own length (a twist, applied in the rest pose); a Vector: that armature-space axis
            v = own_axis(pb.bone) if ax == "own" else ax if isinstance(ax, Vector) else to_arm(AX[ax])
            q = Quaternion(v, D(deg)) @ q
        pb.rotation_quaternion = m.inverted() @ q @ m
        pb.keyframe_insert("rotation_quaternion", frame=f)
        if short(pb.name) == "Hips":
            pb.location = pb.bone.matrix_local.to_3x3().inverted() @ (ROT @ Vector(hips) * h)
            pb.keyframe_insert("location", frame=f)
    arm.rotation_mode = "XYZ"
    arm.rotation_euler.z = D(turn)
    arm.keyframe_insert("rotation_euler", frame=f)


def arms(l, r, lf=0, rf=0):
    # l / r: degrees the arm is raised from horizontal (+ up, - down); lf / rf: forearm bend (+ up)
    return {"LeftArm": [("y", -l)], "RightArm": [("y", r)], "LeftForeArm": [("y", -lf)], "RightForeArm": [("y", rf)]}


def merge(*ds):
    out = {}
    for d in ds:
        for k, v in d.items():
            out.setdefault(k, []).extend(v)
    return out


REST = -55  # arms hang a little out from the sides, as in the lobby picture


def home():
    """The pose every clip starts and ends on (idle's first frame), so the app can cut from any clip to any other."""
    return merge(arms(REST, REST, 10, 10), {"Head": [("x", 2)]})


def idle(arm):
    for f in range(0, 61, 6):
        t = f / 60 * 2 * math.pi
        s, c = math.sin(t), math.cos(t)
        key(arm, f, merge(arms(REST + 3 * s, REST + 3 * s, 10, 10), {"Spine": [("y", 2.5 * s)], "Head": [("y", -5 * s), ("x", 2 * c)]}),
            hips=(0, 0, -0.006 + 0.006 * c))
    return 60


# 使用者 2026-12-07: the paw showed its edge to the camera, like a karate chop. A wave shows the palm.
# The pads face down in the T-pose; turning the right arm chain 90 degrees about its own length turns them to the camera.
# Most of the turn sits on the forearm and paw: turned at the upper arm, the bent forearm swings in over the ear.
PALM = 90
SPREAD = (0.20, 0.47, 0.33)  # share of the turn taken by RightArm, RightForeArm, RightHand
RAISE = 12  # frames to lift the arm from the home pose into the wave, and to lower it again


def wave(arm):
    ua = bone(arm, "RightArm").bone
    tw_ua, tw_fa, tw_h = (k * PALM for k in SPREAD)
    # A child bone turns in its parent's posed frame: undo the upper arm's twist on the rock axis so the paw still
    # rocks side to side, not toward and away from the camera.
    rock = Quaternion(own_axis(ua), D(-tw_ua)) @ to_arm(AX["y"])
    key(arm, 0, home())
    for f in range(RAISE, RAISE + 61, 5):
        t = (f - RAISE) / 60 * 2 * math.pi * 2
        s = math.sin(t)
        # rock 21 +- 12 (was 18 +- 15): 甲's paw touched its ear at the inward end (reviewers, 2026-12-07)
        pose = merge({"RightArm": [("own", tw_ua)], "RightForeArm": [("own", tw_fa)], "RightHand": [("own", tw_h)]},
                     arms(REST, 40, 0, 0), {"RightForeArm": [(rock, 21 + 12 * s)]},
                     {"Head": [("y", 7)], "Spine": [("y", -3)]})
        key(arm, f, pose, hips=(0, 0, -0.008 + 0.008 * math.cos(t)))
    end = RAISE + 60 + RAISE
    key(arm, end, home())
    return end  # the last frame drawn is the one before home: the next clip starts on it


def hop(arm):
    # crouch 2.5% of the height: the chibi's legs are short, so a deeper dip folds the knees past what the auto-rigs
    # skin cleanly; key() bends the knees for it
    seq = [(0, REST, 0), (8, REST - 8, -0.025), (14, 25, 0.07), (20, 35, 0.10), (26, 25, 0.07),
           (32, REST + 5, -0.025), (40, REST, 0)]
    for f, a, z in seq:
        key(arm, f, merge(arms(a, a, 10, 10), {"Head": [("x", -6 if a > 0 else 2)]}), hips=(0, 0, z))
    return 40


def turn(arm):
    # looks round to one side, then the other: the whole body turns, nothing bends far
    for f, ang in [(0, 0), (22, 38), (40, 38), (62, -38), (80, -38), (100, 0), (110, 0)]:
        t = f / 110 * 2 * math.pi
        key(arm, f, merge(arms(REST, REST, 10, 10), {"Head": [("z", 0.25 * ang), ("x", 2)], "Spine": [("y", 2 * math.sin(t))]}),
            hips=(0, 0, -0.004 + 0.004 * math.cos(2 * t)), turn=ang)
    return 110


def lerp_pose(w, target):
    """Blend from home() toward `target` ({bone: [(axis, deg), ...]} on top of home) by w in 0..1."""
    return merge(home(), {b: [(ax, w * deg) for ax, deg in v] for b, v in target.items()})


def think(arm):
    # 2026-12-13 real-time preview: head tilts, the right paw comes up in front of the chin, a little sway.
    # The arms are short: the paw reaches the chest-chin line, not the chin itself; a bigger reach folds the shoulder.
    def pose(w, roll, tap, sway, look):
        return lerp_pose(w, {
            "RightArm": [("y", 30), ("z", 50)],                # up from the hanging rest, then swung forward
            "RightForeArm": [("y", 38 + tap), ("z", 50)],      # bent up and in toward the middle of the body
            "LeftArm": [("y", -6), ("z", -12)],                # the other paw comes a little up and forward too
            "Head": [("y", roll), ("x", look)],
            "Spine": [("y", sway)],
        })
    key(arm, 0, home())
    key(arm, 14, pose(1, 9, 0, 1.5, -5), hips=(0, 0, -0.004))
    for f in range(20, 77, 6):  # hold: the head drifts from one tilt to the other, the paw taps twice
        t = (f - 14) / 62
        roll = 9 * math.cos(t * math.pi * 1.0) + 2
        tap = 5 * math.sin(t * math.pi * 4) if 0.15 < t < 0.75 else 0
        key(arm, f, pose(1, roll, tap, 1.5 * math.cos(t * math.pi * 2), -5 - 2 * math.sin(t * math.pi)),
            hips=(0, 0, -0.004 - 0.003 * math.sin(t * math.pi * 2) ** 2))
    key(arm, 90, home())
    return 90


def lookaround(arm):
    # glances left, then right, then back: the head turns, the chest follows a little, the body stays put
    def pose(yaw, roll=0.0, nod=0.0):
        return merge(home(), {"Head": [("z", yaw), ("y", roll), ("x", nod)], "Spine": [("z", 0.3 * yaw), ("y", 0.08 * yaw)]})
    seq = [(0, 0, 0, 0), (10, 30, 4, -2), (20, 31, 5, -3), (28, 29, 4, -2), (42, -30, -4, -2), (52, -31, -5, -3),
           (60, -29, -4, -2), (72, 0, 0, 1), (80, 0, 0, 0)]
    for f, yaw, roll, nod in seq:
        key(arm, f, pose(yaw, roll, nod) if f not in (0, 80) else home(), hips=(0, 0, -0.003 if 0 < f < 80 else 0))
    return 80


def cheer(arm):
    # crouch, a little jump with both paws up, two happy pumps, settle. Arms stop near 40 degrees up, as in the wave.
    seq = [(0, REST, 10, 0, 2), (8, REST - 6, 10, -0.02, 4), (16, 36, 22, 0.05, -8), (24, 30, 18, -0.015, -6),
           (32, 42, 24, 0, -8), (40, 28, 18, -0.012, -6), (48, 42, 24, 0, -8), (60, 10, 14, -0.006, -2),
           (72, REST, 10, 0, 2)]
    for f, a, fa, z, nod in seq:
        if f in (0, 72):
            key(arm, f, home())
            continue
        key(arm, f, merge(arms(a, a, fa, fa), {"Head": [("x", nod)], "Spine": [("x", -2 if a > 0 else 1)]}), hips=(0, 0, z))
    return 72


CLIPS = {"idle": idle, "wave": wave, "hop": hop, "turn": turn, "think": think, "lookaround": lookaround, "cheer": cheer}


def stage(arm):
    """Camera, lights and film like the lobby picture: seen a little from above and from its right, warm key light top left."""
    sc = bpy.context.scene
    for eng in ("BLENDER_EEVEE_NEXT", "BLENDER_EEVEE"):
        try:
            sc.render.engine = eng
            break
        except TypeError:
            pass
    sc.render.resolution_x = sc.render.resolution_y = SIZE
    sc.render.film_transparent = True
    sc.view_settings.view_transform = "Standard"
    sc.view_settings.look = "None"
    try:
        sc.eevee.taa_render_samples = 64
    except AttributeError:
        pass
    world = bpy.data.worlds.new("w")
    world.use_nodes = True
    bg = next(n for n in world.node_tree.nodes if n.type == "BACKGROUND")
    bg.inputs[0].default_value = (0.42, 0.40, 0.38, 1)
    bg.inputs[1].default_value = 0.45
    sc.world = world

    meshes = [o for o in bpy.data.objects if o.type == "MESH"]
    lo = Vector((1e9,) * 3)
    hi = Vector((-1e9,) * 3)
    bpy.context.view_layer.update()
    for o in meshes:
        for c in o.bound_box:
            w = o.matrix_world @ Vector(c)
            lo = Vector(map(min, lo, w))
            hi = Vector(map(max, hi, w))
    centre = (lo + hi) / 2
    h = hi.z - lo.z

    # glTF faces the character down -Y in Blender; the camera stands in front, a little to its right and above
    cam = bpy.data.objects.new("cam", bpy.data.cameras.new("cam"))
    sc.collection.objects.link(cam)
    sc.camera = cam
    cam.data.lens = 85
    # 2.75 heights left about 6% headroom, and the hop rises 10%: the horns left the frame (reviewers, 2026-12-07).
    # Further back and aimed a little higher, the top of the hop keeps about 6% clear and the crouch stays in frame.
    dist = h * 3.0
    az, el = D(-18), D(12)
    cam.location = centre + Vector((dist * math.sin(az), -dist * math.cos(az) * math.cos(el), dist * math.sin(el)))
    target = centre + Vector((0, 0, 0.03 * h))
    cam.rotation_euler = (target - cam.location).to_track_quat("-Z", "Y").to_euler()

    def light(name, kind, energy, loc, color, size):
        l = bpy.data.objects.new(name, bpy.data.lights.new(name, kind))
        l.data.energy = energy
        l.data.color = color
        if kind == "AREA":
            l.data.size = size * h
        sc.collection.objects.link(l)
        l.location = centre + Vector(loc) * h
        l.rotation_euler = (centre - l.location).to_track_quat("-Z", "Y").to_euler()
        return l

    s = h * h  # area-light energy scales with the square of the distance
    light("key", "AREA", 120 * s, (-1.6, -2.2, 2.0), (1.0, 0.93, 0.82), 1.6)
    light("fill", "AREA", 35 * s, (2.0, -1.8, 0.6), (0.85, 0.9, 1.0), 2.2)
    light("rim", "AREA", 140 * s, (0.8, 2.2, 1.6), (1.0, 0.86, 0.62), 1.2)
    for o in meshes:
        for slot in o.material_slots:
            mat = slot.material
            if not mat or not mat.use_nodes:
                continue
            bsdf = next((n for n in mat.node_tree.nodes if n.type == "BSDF_PRINCIPLED"), None)
            if bsdf and "Sheen Weight" in bsdf.inputs:
                bsdf.inputs["Sheen Weight"].default_value = 0.35  # soft fur glow at grazing angles
    return h


def render(arm, name, end):
    sc = bpy.context.scene
    sc.frame_start, sc.frame_end = 0, end - 1
    sc.render.image_settings.file_format = "PNG"
    sc.render.image_settings.color_mode = "RGBA"
    sc.render.filepath = os.path.join(OUT, "frames", name, "f_")
    bpy.ops.render.render(animation=True)
    print("RENDERED", name)


def export(arm, name, end):
    sc = bpy.context.scene
    sc.frame_start, sc.frame_end = 0, end
    act = arm.animation_data.action
    act.name = name
    bpy.ops.object.select_all(action="SELECT")
    bpy.ops.export_scene.gltf(filepath=os.path.join(OUT, f"{name}.glb"), export_format="GLB", export_animations=True,
                              export_frame_range=True, export_force_sampling=True, export_animation_mode="ACTIVE_ACTIONS")
    print("EXPORTED", name)


def combined():
    """Every clip as its own named action on one armature, exported together with smaller textures."""
    arm = load()
    names = [n for n in CLIPS if not ONLY or n in ONLY]
    for name in names:
        act = bpy.data.actions.new(name)
        act.use_fake_user = True
        arm.animation_data.action = act
        end = CLIPS[name](arm)
        act.use_frame_range = True
        act.frame_start, act.frame_end = 0, end
        print("CLIP", name, end, "frames", round(end / FPS, 3), "s")
    arm.animation_data.action = bpy.data.actions[names[0]]
    bpy.context.scene.frame_set(0)
    lim, lim_base = int(os.environ.get("MASCOT_TEX", 1024)), int(os.environ.get("MASCOT_TEX_BASE", 2048))
    base = set()
    for mat in bpy.data.materials:
        if mat.use_nodes:
            bsdf = next((n for n in mat.node_tree.nodes if n.type == "BSDF_PRINCIPLED"), None)
            for link in (bsdf.inputs["Base Color"].links if bsdf else []):
                if link.from_node.type == "TEX_IMAGE" and link.from_node.image:
                    base.add(link.from_node.image.name)
    for im in bpy.data.images:
        n = lim_base if im.name in base else lim
        if im.size[0] > n or im.size[1] > n:
            print("TEX", im.name, tuple(im.size), "->", n)
            im.scale(n, n)
    bpy.ops.object.select_all(action="SELECT")
    path = os.path.join(OUT, "mascot-all.glb")
    bpy.ops.export_scene.gltf(filepath=path, export_format="GLB", export_animations=True,
                              export_animation_mode="ACTIONS", export_force_sampling=True, export_frame_range=False,
                              export_image_format="JPEG", export_jpeg_quality=int(os.environ.get("MASCOT_JPEG", 88)),
                              export_draco_mesh_compression_enable=False)
    print("EXPORTED", path, os.path.getsize(path))


def usdz():
    """For the iPhone (RealityKit): a USD file holds one animation, so every clip is baked onto one timeline, end to
    end, and the app trims it back into clips by time (AnimationView trimStart / trimEnd, in seconds). The whole-body
    turn is keyed on the armature object, which a USD skeleton does not carry, so it is folded into the root bones.
    Writes <outdir>/mascot.usdz and <outdir>/mascot-clips.json ({clip: [first frame, last frame]}, 30 fps)."""
    import json
    arm = load()
    sc = bpy.context.scene
    names = [n for n in CLIPS if not ONLY or n in ONLY]
    clips = {}
    for name in names:
        act = bpy.data.actions.new(name)
        act.use_fake_user = True
        arm.animation_data.action = act
        clips[name] = (act, CLIPS[name](arm))
    up = to_arm(AX["z"])
    roots = [pb for pb in arm.pose.bones if pb.parent is None]
    samples, ranges, offset = [], {}, 0
    for name in names:
        act, end = clips[name]
        arm.animation_data.action = act
        for f in range(end + 1):
            sc.frame_set(f)
            pose = {pb.name: (pb.location.copy(), pb.rotation_quaternion.copy(), pb.scale.copy()) for pb in arm.pose.bones}
            samples.append((offset + f, pose, arm.rotation_euler.z))
        ranges[name] = [offset, offset + end]
        offset += end + 1
    master = bpy.data.actions.new("all")
    arm.animation_data.action = master
    arm.rotation_euler = (0, 0, 0)
    for f, pose, turn in samples:
        for pb in arm.pose.bones:
            pb.location, pb.rotation_quaternion, pb.scale = pose[pb.name]
        if abs(turn) > 1e-6:
            bpy.context.view_layer.update()
            for pb in roots:
                pb.matrix = Matrix.Rotation(turn, 4, up) @ pb.matrix
        for pb in arm.pose.bones:
            for path in ("location", "rotation_quaternion", "scale"):
                pb.keyframe_insert(path, frame=f)
    for name in names:
        bpy.data.actions.remove(clips[name][0])
    sc.frame_start, sc.frame_end = 0, offset - 1
    sc.frame_set(0)
    path = os.path.join(OUT, "mascot.usdz")
    bpy.ops.wm.usd_export(filepath=path, **USD_ARGS)
    with open(os.path.join(OUT, "mascot-clips.json"), "w") as fh:
        json.dump({"fps": FPS, "clips": ranges}, fh, indent=1)
    print("EXPORTED", path, os.path.getsize(path), ranges)


# Blender 5.2's wm.usd_export options (read off the operator): RealityKit wants Y up and UsdPreviewSurface materials.
USD_ARGS = dict(export_animation=True, export_armatures=True, only_deform_bones=True, export_shapekeys=False,
                export_lights=False, export_cameras=False, export_curves=False, export_points=False,
                export_volumes=False, export_hair=False, generate_preview_surface=True,
                generate_materialx_network=False, convert_orientation=True, export_global_forward_selection="NEGATIVE_Z",
                export_global_up_selection="Y", triangulate_meshes=True, export_custom_properties=False,
                usdz_downscale_size=os.environ.get("MASCOT_USDZ_TEX", "2048"), convert_world_material=False)

if MODE == "combined":
    combined()
    CLIPS_TO_RUN = {}
elif MODE == "usdz":
    usdz()
    CLIPS_TO_RUN = {}
else:
    CLIPS_TO_RUN = CLIPS

for name, fn in CLIPS_TO_RUN.items():
    if ONLY and name not in ONLY:
        continue
    arm = load()
    end = fn(arm)
    for a in bpy.data.actions:
        for fc in getattr(a, "fcurves", []):
            for kp in fc.keyframe_points:
                kp.interpolation = "BEZIER"
    if MODE in ("export", "both"):
        export(arm, name, end)
    if MODE in ("render", "both"):
        stage(arm)
        render(arm, name, end)
