"""Bake Pulchra and the local reference animations with Blender 4.5.

Run from the project root: blender -b --python scripts/prepare-pulchra.py
Original archives and donor assets are read-only.
"""
import bpy, math, json, hashlib, tempfile, zipfile, shutil, statistics
from pathlib import Path
from mathutils import Matrix, Vector
from urllib.parse import unquote

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "Assets/custom-models/pulchra-prepared"
ARCHIVE = ROOT / "Assets/custom-models/pulchra/source/pulchra-zenless-zone-zero-game-character.zip"
MIX = ROOT / "Assets/animations/mixamo"
LIB = ROOT / "Assets/animations/quaternius"
DISPLAY_HEIGHT = 1.843473  # Glaceon neutral face-to-floor height at scale 1.25.
TEXTURES = {"体.png":"body.png","毛.png":"fur.png","毛2.png":"fur2.png","颜.png":"face.png","髮.png":"hair.png","武器1.png":"weapon.png"}
# Wrist-local palm centroid measured from the original skinned hand.
# Native item grip offsets are resolved from the loaded model by the renderer.
ITEM_SOCKET = [-0.348864,0.392320,-0.053024]
ITEM_SOCKET_ROTATION = [-0.509998, -0.838283, -0.147812, 0.123837]
# Input names, drive policy, and source. Directional run uses the corresponding
# authored strafe cycle until separately authored strafing runs are available.
CLIPS = {
 "idle":("mix","Idle.fbx",True,"time"), "walk":("mix","Walking.fbx",True,"distance"),
 "run":("mix","Running.fbx",True,"distance"), "backward":("mix","Walking Backwards.fbx",True,"distance"),
 "runBackward":("mix","Running Backward.fbx",True,"distance"),
 "strafeLeft":("mix","Left Strafe Walk.fbx",True,"distance"), "strafeRight":("mix","Right Strafe Walking.fbx",True,"distance"),
 "runLeft":("mix","Left Strafe.fbx",True,"distance"), "runRight":("mix","Right Strafe.fbx",True,"distance"),
 "crouchIdle":("mix","Crouch Idle.fbx",True,"time"), "crouchWalk":("mix","Crouched Walking.fbx",True,"distance"),
 "crouchLeft":("mix","Crouched Sneaking Left.fbx",True,"distance"), "crouchRight":("mix","Crouched Sneaking Right.fbx",True,"distance"),
 "crouchDown":("mix","Standing To Crouched.fbx",False,"time"), "crouchUp":("mix","Crouched To Standing.fbx",False,"time"),
 "jump":("q1","Jump_Start",False,"time"), "fall":("q1","Jump_Loop",True,"time"), "land":("q1","Jump_Land",False,"time"),
 "swordIdle":("mix","Great Sword Idle.fbx",True,"time"), "sword":("q2","Sword_Regular_A",True,"time"), "swing":("q1","Punch_Jab",False,"time"),
 "block":("q2","Sword_Block",False,"time"), "throw":("q2","OverhandThrow",False,"time"),
 "place":("q1","Interact",False,"time"), "break":("q2","TreeChopping_Loop",True,"time"),
}
ROLES={"pelvis":"下半身","spine":"上半身","spine1":"上半身1","spine2":"上半身2","neck":"首","head":"頭"}
MAP={"下半身":("bip_pelvis","pelvis"),"上半身":("bip_spine_0","spine_01"),"上半身1":("bip_spine_1","spine_02"),"上半身2":("bip_spine_3","spine_03"),"首":("bip_neck","neck_01"),"頭":("bip_head","Head")}
for side,jp,s in (("left","左","l"),("right","右","r")):
 for role, target, mix, q in (("Shoulder","肩","collar","clavicle"),("UpperArm","腕","upperArm","upperarm"),("Forearm","ひじ","lowerArm","lowerarm"),("Hand","手首","hand","hand"),("Thigh","足","hip","thigh"),("Shin","ひざ","knee","calf"),("Foot","足首","foot","foot"),("Toe","つま先","toe","ball")):
  name=jp+target; ROLES[side+role]=name; MAP[name]=("bip_"+mix+"_"+s.upper(),q+"_"+s)
 for target,mix,q in (("足D","hip","thigh"),("ひざD","knee","calf"),("足首D","foot","foot"),("足先EX","toe","ball")):
  MAP[jp+target]=("bip_"+mix+"_"+s.upper(),q+"_"+s)
 for target,mix,q in (("親指","thumb","thumb"),("人指","index","index"),("中指","middle","middle"),("薬指","ring","ring"),("小指","pinky","pinky")):
  for i in range(3):
   n=jp+target+("０１２"[i] if target=="親指" else "１２３"[i]); MAP[n]=("bip_"+mix+"_%d_"%i+s.upper(),q+"_0%d_"%(i+1)+s)
   digit={"親指":"thumb","人指":"index","中指":"middle","薬指":"ring","小指":"pinky"}[target]
   ROLES[f"finger.{digit}.{i}.{s.upper()}"]=n

MIX_NAMES={"pelvis":"Hips","spine_01":"Spine","spine_02":"Spine1","spine_03":"Spine2","neck_01":"Neck","Head":"Head"}
for side,label in (("l","Left"),("r","Right")):
 for q,m in (("clavicle","Shoulder"),("upperarm","Arm"),("lowerarm","ForeArm"),("hand","Hand"),("thigh","UpLeg"),("calf","Leg"),("foot","Foot"),("ball","ToeBase")):
  MIX_NAMES[q+"_"+side]=label+m
 for digit in ("thumb","index","middle","ring","pinky"):
  for i in range(1,4): MIX_NAMES[digit+"_0%d_"%i+side]=label+"Hand"+digit.title()+str(i)
MAP={name:("mixamorig:"+MIX_NAMES[q],q) for name,(_,q) in MAP.items()}
# These bones deform the weighted leg meshes; the similarly named non-D bones
# are animator controls and carry no skin weights.
for side, jp in (("left","左"),("right","右")):
 ROLES[side+"Thigh"]=jp+"足D"; ROLES[side+"Shin"]=jp+"ひざD"
 ROLES[side+"Foot"]=jp+"足首D"; ROLES[side+"Toe"]=jp+"足先EX"
SEGMENT_ROLES=[("pelvis","spine"),("spine","spine1"),("spine1","spine2"),("spine2","neck"),("neck","head")]
for side in ("left","right"):
 SEGMENT_ROLES.extend((side+a,side+b) for a,b in (("Shoulder","UpperArm"),("UpperArm","Forearm"),("Forearm","Hand"),("Thigh","Shin"),("Shin","Foot"),("Foot","Toe")))
 for digit in ("thumb","index","middle","ring","pinky"):
  SEGMENT_ROLES.extend((f"finger.{digit}.{i}.{side[0].upper()}",f"finger.{digit}.{i+1}.{side[0].upper()}") for i in (0,1))

def digest(path): return hashlib.sha256(path.read_bytes()).hexdigest()
def delete_objects(objects):
 for o in list(objects): bpy.data.objects.remove(o,do_unlink=True)
def clear_pose(arm):
 for p in arm.pose.bones: p.matrix_basis=Matrix.Identity(4)
def sole_vertices(meshes):
 wanted={"左足首D","左足先EX","右足首D","右足先EX"}; found=[]
 for mesh in meshes:
  groups={g.index:g.name for g in mesh.vertex_groups}
  indices={i for i,n in groups.items() if n in wanted}
  vertices=[v.index for v in mesh.data.vertices if any(g.group in indices and g.weight>.05 for g in v.groups)]
  if vertices: found.append((mesh,vertices))
 assert found, "No weighted foot/toe vertices"
 return found
def sole_min(sole,evaluated=False):
 z=float("inf"); depsgraph=bpy.context.evaluated_depsgraph_get() if evaluated else None
 for mesh,indices in sole:
  obj=mesh.evaluated_get(depsgraph) if evaluated else mesh
  data=obj.to_mesh() if evaluated else obj.data
  z=min(z,min((obj.matrix_world @ data.vertices[i].co).z for i in indices))
  if evaluated: obj.to_mesh_clear()
 return z
def character_basis(arm,hip,head,left_shoulder,right_shoulder,left_foot,left_toe,right_foot,right_toe):
 def point(name): return arm.matrix_world @ arm.data.bones[name].head_local
 up=(point(head)-point(hip)).normalized()
 toes=((point(left_toe)-point(left_foot))+(point(right_toe)-point(right_foot)))*.5
 forward=(toes-up*toes.dot(up)).normalized(); right=up.cross(forward).normalized()
 lateral=(point(right_shoulder)-point(left_shoulder)).normalized()
 side_alignment=lateral.dot(right)
 assert abs(side_alignment)>.2, (arm.name,side_alignment)
 forward=right.cross(up).normalized()
 return Matrix((right,up,forward)).transposed().to_quaternion().normalized(),side_alignment
def opposite_side(name,kind):
 if kind=="mix":
  if "Left" in name:return name.replace("Left","Right")
  if "Right" in name:return name.replace("Right","Left")
 else:
  parts=name.split("_")
  for i,p in enumerate(parts):
   if p=="l":parts[i]="r"
   elif p=="r":parts[i]="l"
  return "_".join(parts)
 return name
def infer_stride(foot_tracks,height,duration,ground):
 scale=DISPLAY_HEIGHT/height
 planted=[]; diagnostics={}
 for bone,points in foot_tracks.items():
  low=min(p.z for p in points); mask=[]
  for i,p in enumerate(points):
   a=points[max(0,i-1)]; b=points[min(len(points)-1,i+1)]
   vz=abs(b.z-a.z)*30/max(1,min(len(points)-1,i+1)-max(0,i-1))
   mask.append(p.z<=low+height*.08 and vz<=height*.15)
  segments=[]; start=None
  for i,on in enumerate(mask+[False]):
   if on and start is None: start=i
   elif not on and start is not None:
    if i-start>=3: segments.append((start,i-1))
    start=None
  rates=[]
  for a,b in segments:
   seconds=(b-a)/30
   vx=-(points[b].x-points[a].x)/seconds; vy=-(points[b].y-points[a].y)/seconds
   rates.append((vx,vy,seconds))
  for rate in rates: planted.append(rate)
  diagnostics[bone]={"stanceFrames":sum(b-a+1 for a,b in segments),"intervals":len(segments),"lowestClearance":round((low-ground)/height,5),"meanVelocity":([round(sum(v[i]*v[2] for v in rates)/sum(v[2] for v in rates)*scale,5) for i in (0,1)] if rates else None)}
 if planted:
  total=sum(v[2] for v in planted); vx=sum(v[0]*v[2] for v in planted)/total; vy=sum(v[1]*v[2] for v in planted)/total
  speed=math.hypot(vx,vy); residual=math.sqrt(sum(((v[0]-vx)**2+(v[1]-vy)**2)*v[2] for v in planted)/total)
  if speed<=.02 or residual>speed*.25:
   tight=[]
   for points in foot_tracks.values():
    low=min(p.z for p in points)
    mask=[p.z<=low+height*.01 for p in points]
    for i in range(1,len(points)-1):
     a,b=points[i-1],points[i+1]
     if all(mask[i-1:i+2]) and abs(b.z-a.z)*15<=height*.15:
      tight.append((-(b.x-a.x)*15,-(b.y-a.y)*15))
   if len(tight)>=4:
    vx,vy=(statistics.median(v[i] for v in tight) for i in (0,1))
    speed=math.hypot(vx,vy)
    tight_residual=math.sqrt(sum((v[0]-vx)**2+(v[1]-vy)**2 for v in tight)/len(tight))
    diagnostics["fit"]={"method":"tight-contact-median","samples":len(tight),"broadResidual":round(residual*scale,5)}
    residual=tight_residual
  if speed>0.02: return speed*duration*scale,False,round(residual*scale,5),diagnostics
 # In-place or malformed donors may not include a stable planted interval.
 extent=sum(math.hypot(max(p.x for p in pts)-min(p.x for p in pts),max(p.y for p in pts)-min(p.y for p in pts)) for pts in foot_tracks.values())/len(foot_tracks)
 return extent/height*DISPLAY_HEIGHT,True,None,diagnostics
def verify_stride_fit():
 # A low returning foot must not cancel the velocity of the planted foot.
 tracks={}
 for foot,offset in (("left",0),("right",.5)):
  pts=[]
  for i in range(31):
   phase=(i/30+offset)%1
   x=-phase if phase<.5 else phase-1
   z=0 if phase<.5 else .05*math.sin((phase-.5)*math.tau)
   pts.append(Vector((x,0,z)))
  tracks[foot]=pts
 stride,_,_,_=infer_stride(tracks,DISPLAY_HEIGHT,1,0)
 assert abs(stride-1)<.1,("returning-foot stride regression",stride)

def main():
 verify_stride_fit()
 bpy.ops.wm.read_factory_settings(use_empty=True)
 bpy.context.scene.render.fps=30; bpy.context.scene.render.fps_base=1
 before=digest(ARCHIVE)
 with tempfile.TemporaryDirectory(prefix="pulchra-") as temp:
  with zipfile.ZipFile(ARCHIVE) as z: z.extractall(temp)
  bpy.ops.import_scene.fbx(filepath=str(Path(temp)/"source/lkjfklsdja.fbx"),use_anim=False)
  target=next(o for o in bpy.data.objects if o.type=="ARMATURE")
  for o in list(bpy.data.objects):
   if o.type=="MESH" and o.name.startswith("武器"): bpy.data.objects.remove(o,do_unlink=True)
  for mat in bpy.data.materials:
   if not mat.use_nodes: continue
   bs=next((n for n in mat.node_tree.nodes if n.type=="BSDF_PRINCIPLED"),None)
   fur_alpha=[]
   for n in mat.node_tree.nodes:
    if n.type=="TEX_IMAGE" and n.image:
     source_name=Path(n.image.filepath.replace("\\","/")).name
     path=Path(temp)/"textures"/source_name
     if path.exists():
      n.image=bpy.data.images.load(str(path),check_existing=True); n.image.name=TEXTURES.get(source_name,"texture.png"); n.image.pack()
      if source_name in ("毛.png","毛2.png"): fur_alpha.append(n)
   if bs:
    for link in list(bs.inputs["Alpha"].links): mat.node_tree.links.remove(link)
    bs.inputs["Alpha"].default_value=1.0
    if fur_alpha:
     clip=mat.node_tree.nodes.new("ShaderNodeMath"); clip.operation="GREATER_THAN"; clip.inputs[1].default_value=0.4
     mat.node_tree.links.new(fur_alpha[0].outputs["Alpha"],clip.inputs[0]); mat.node_tree.links.new(clip.outputs[0],bs.inputs["Alpha"])
     mat.surface_render_method="DITHERED"
  meshes=[o for o in bpy.data.objects if o.type=="MESH"]
  sole=sole_vertices(meshes)
  # The FBX armature's local Y is rotated into Blender world Z. The profile
  # uses face-to-foot body height; ears and hair keep their native proportions.
  ground=sole_min(sole)
  face=next(o for o in meshes if o.name=="颜")
  height=max((face.matrix_world @ v.co).z for v in face.data.vertices)-ground
  assert height>0
  # MMD upper/lower torso branches are siblings: donor hip travel belongs to their shared root.
  ancestors=set(); ancestor=target.data.bones[ROLES["pelvis"]]
  while ancestor is not None: ancestors.add(ancestor.name); ancestor=ancestor.parent
  body_root=target.data.bones[ROLES["spine"]]
  while body_root.name not in ancestors: body_root=body_root.parent
  assert body_root.name not in (ROLES["pelvis"],ROLES["spine"]), "Expected a shared torso parent"
  ROLES["bodyRoot"]=body_root.name
  target.animation_data_create()
  source_hashes={str(ARCHIVE.relative_to(ROOT)):before}
  clipmeta={}; report={}; grip_pose={}; ready_pose={}; ready_root_location=None
  right_finger_names={name for role,name in ROLES.items() if role.startswith("finger.") and role.endswith(".R")}
  # Store target rest orientations in world space: FBX object transforms differ.
  rootq=target.matrix_world.to_quaternion().normalized()
  localrest={b.name:(b.parent.matrix_local.inverted() @ b.matrix_local).to_quaternion() if b.parent else b.matrix_local.to_quaternion() for b in target.data.bones}
  bone_order=[]; ordered=set(); pending=list(target.data.bones)
  while pending:
   ready=[b for b in pending if b.parent is None or b.parent.name in ordered]
   assert ready, "Cyclic target skeleton"
   for b in ready: bone_order.append(b); ordered.add(b.name); pending.remove(b)
  rest={b.name:(rootq @ b.matrix_local.to_quaternion()).normalized() for b in target.data.bones}
  target_basis,target_side_alignment=character_basis(target,ROLES["pelvis"],ROLES["head"],ROLES["leftShoulder"],ROLES["rightShoulder"],ROLES["leftFoot"],ROLES["leftToe"],ROLES["rightFoot"],ROLES["rightToe"])
  for clip,(kind,src,loop,drive) in CLIPS.items():
   for track in target.animation_data.nla_tracks: track.mute=True
   old=set(bpy.data.objects); old_actions=set(bpy.data.actions)
   if kind=="mix":
    path=MIX/src; bpy.ops.import_scene.fbx(filepath=str(path),use_anim=True)
   else:
    path=LIB/("library-1/UAL1_Standard.glb" if kind=="q1" else "library-2/UAL2_Standard.glb")
    bpy.ops.import_scene.gltf(filepath=str(path))
   source_hashes[str(path.relative_to(ROOT))]=digest(path)
   added=set(bpy.data.objects)-old; donor=next(o for o in added if o.type=="ARMATURE")
   if kind!="mix":
    donor.animation_data_create(); donor.animation_data.action=next(a for a in set(bpy.data.actions)-old_actions if a.name==src or a.name.startswith(src+".")); [setattr(t,"mute",True) for t in donor.animation_data.nla_tracks]
   action=donor.animation_data.action
   assert action, (clip,src)
   start,end=action.frame_range; count=max(1,round(end-start)); fps=30
   drest={name:(donor.matrix_world.to_quaternion() @ b.matrix_local.to_quaternion()).normalized() for name,b in donor.data.bones.items()}
   mapped={t:(pair[0] if kind=="mix" else pair[1]) for t,pair in MAP.items() if t in target.pose.bones and (pair[0] if kind=="mix" else pair[1]) in donor.pose.bones}
   assert all(ROLES[x] in mapped for x in ("pelvis","head","leftHand","rightHand","leftThigh","rightThigh")), (clip,mapped)
   donor_basis,side_alignment=character_basis(donor,mapped[ROLES["pelvis"]],mapped[ROLES["head"]],mapped[ROLES["leftShoulder"]],mapped[ROLES["rightShoulder"]],mapped[ROLES["leftFoot"]],mapped[ROLES["leftToe"]],mapped[ROLES["rightFoot"]],mapped[ROLES["rightToe"]])
   side_swapped=side_alignment*target_side_alignment<0
   if side_swapped: mapped={t:opposite_side(d,kind) if opposite_side(d,kind) in donor.pose.bones else d for t,d in mapped.items()}
   basis_align=(target_basis @ donor_basis.inverted()).normalized()
   hip_name=mapped[ROLES["pelvis"]]; top_name=mapped[ROLES["head"]]
   toe_names=[mapped[ROLES[x]] for x in ("leftToe","rightToe")]
   donor_height=max((donor.matrix_world @ donor.data.bones[top_name].head_local).z,
                    (donor.matrix_world @ donor.data.bones[top_name].tail_local).z)-min((donor.matrix_world @ donor.data.bones[n].head_local).z for n in toe_names)
   assert donor_height>1e-5, (clip,donor_height)
   hip_rest=donor.data.bones[hip_name].head_local.copy(); hip_deltas=[]
   for k in range(count+1):
    bpy.context.scene.frame_set(round(start+k)); bpy.context.view_layer.update()
    hip_deltas.append(donor.matrix_world.to_3x3() @ (donor.pose.bones[hip_name].head-hip_rest))
   out=bpy.data.actions.new(clip); target.animation_data.action=out
   motion={n:[] for n in mapped}; foot_tracks={ROLES[x]:[] for x in ("leftFoot","rightFoot")}; ground_errors=[]; pelvis_offsets=[]
   for k in range(count+1):
    bpy.context.scene.frame_set(round(start+k)); bpy.context.view_layer.update()
    desired={t:(basis_align @ (donor.matrix_world.to_quaternion() @ donor.pose.bones[d].matrix.to_quaternion()).normalized() @ drest[d].inverted() @ basis_align.inverted() @ rest[t]).normalized() for t,d in mapped.items()}
    direction_corrections={}
    for parent_role,child_role in SEGMENT_ROLES:
     parent,child=ROLES[parent_role],ROLES[child_role]
     if parent not in desired or child not in mapped: continue
     source_parent,source_child=mapped[parent],mapped[child]
     target_rest=(target.matrix_world @ target.data.bones[child].head_local)-(target.matrix_world @ target.data.bones[parent].head_local)
     current=(desired[parent] @ rest[parent].inverted()) @ target_rest
     source=basis_align @ (donor.matrix_world.to_3x3() @ (donor.pose.bones[source_child].head-donor.pose.bones[source_parent].head))
     if current.length<1e-7 or source.length<1e-7: continue
     correction=current.normalized().rotation_difference(source.normalized())
     desired[parent]=(correction @ desired[parent]).normalized()
     direction_corrections[parent_role+"->"+child_role]=math.degrees(correction.angle)
    # The metal claws span distal joints; retarget their base, keep each claw rigid.
    for side in ("L","R"):
     for digit in ("thumb","index","middle","ring","pinky"):
      for segment in (1,2):
       parent=ROLES[f"finger.{digit}.{segment-1}.{side}"]; child=ROLES[f"finger.{digit}.{segment}.{side}"]
       if parent in desired and child in desired:
        desired[child]=(desired[parent] @ rest[parent].inverted() @ rest[child]).normalized()
    clear_pose(target); world={}
    for bone in bone_order:
     parentworld=(rootq if bone.parent is None else world[bone.parent.name])
     if bone.name in desired:
      q=(localrest[bone.name].inverted() @ parentworld.inverted() @ desired[bone.name]).normalized()
      assert all(math.isfinite(v) for v in q) and abs(q.magnitude-1)<1e-4
      blend=min(1.0,k/2.0,(count-k)/2.0) if clip=="sword" else 1.0
      if clip=="sword" and bone.name in ready_pose: q=ready_pose[bone.name].slerp(q,blend)
      p=target.pose.bones[bone.name]; p.rotation_mode="QUATERNION"; p.rotation_quaternion=q
      p.keyframe_insert(data_path="rotation_quaternion",frame=k+1,group=bone.name)
      motion[bone.name].append(q.copy()); world[bone.name]=(parentworld @ localrest[bone.name] @ q).normalized()
      if clip=="swordIdle" and k==0: ready_pose[bone.name]=q.copy()
      if clip=="swordIdle" and k==0 and bone.name in right_finger_names:
       grip_pose[bone.name]=[q.x,q.y,q.z,q.w]
     else: world[bone.name]=(parentworld @ localrest[bone.name]).normalized()
    root_delta=basis_align @ hip_deltas[k].copy(); root_end=basis_align @ hip_deltas[-1]
    if clip in ("jump","fall"):
     root_delta.x=0; root_delta.y=0; root_delta.z=0
    elif clip in ("crouchDown","crouchUp","land"):
     root_delta.x-=root_end.x*k/count; root_delta.y-=root_end.y*k/count
    else: root_delta-=root_end*k/count
    root_local=target.matrix_world.to_3x3().inverted() @ (root_delta*(height/donor_height))
    root_local=body_root.matrix_local.to_3x3().inverted() @ root_local
    blend=min(1.0,k/2.0,(count-k)/2.0) if clip=="sword" else 1.0
    if clip=="sword" and ready_root_location is not None: root_local=ready_root_location.lerp(root_local,blend)
    pelvis=target.pose.bones[body_root.name]; pelvis.location=root_local
    pelvis.keyframe_insert(data_path="location",frame=k+1,group=pelvis.name)
    pelvis_offsets.append(root_delta.length*height/donor_height)
    bpy.context.view_layer.update()
    if clip not in ("jump","fall"):
     error=ground-sole_min(sole,evaluated=True)
     if abs(error)>height*.001:
      up_local=target.matrix_world.to_3x3().inverted() @ Vector((0,0,error))
      up_local=target.data.bones[pelvis.name].matrix_local.to_3x3().inverted() @ up_local
      pelvis.location+=up_local; pelvis.keyframe_insert(data_path="location",frame=k+1,group=pelvis.name)
      bpy.context.view_layer.update(); error=ground-sole_min(sole,evaluated=True)
     ground_errors.append(error)
    if clip=="swordIdle" and k==0: ready_root_location=pelvis.location.copy()
    for bone in foot_tracks: foot_tracks[bone].append((target.matrix_world @ target.pose.bones[bone].matrix).translation.copy())
   target.animation_data.action=None
   track=target.animation_data.nla_tracks.new(); track.name=clip; track.strips.new(clip,1,out)
   # Root motion stays out of the clip; infer game travel from planted-foot drift.
   stride,estimated,contactResidual,contacts=infer_stride(foot_tracks,height,count/fps,ground) if drive=="distance" else (0,False,None,{})
   if drive=="distance": assert stride>0 and math.isfinite(stride), (clip,stride,height)
   clipmeta[clip]={"animation":clip,"loop":loop,"drive":drive,"stride":round(stride,5)}
   report[clip]={"source":src,"frames":count,"duration":round(count/fps,5),"stride":round(stride,5),"strideEstimated":estimated,"stanceResidual":contactResidual,"contacts":contacts,"pelvisOffsetMax":round(max(pelvis_offsets)*DISPLAY_HEIGHT/height,5),"groundErrorMax":round(max((abs(x) for x in ground_errors),default=0)*DISPLAY_HEIGHT/height,5),"basisAlignment":[round(v,5) for v in basis_align],"shoulderSideAlignment":round(side_alignment,5),"sideSwapped":side_swapped,"poseDirectionCorrectionMaxDeg":round(max(direction_corrections.values(),default=0),2),"poseDirectionCorrections":{n:round(a,2) for n,a in direction_corrections.items()},"mappedBones":len(mapped),"movingBones":sum(any(abs(q.dot(a[0]))<0.99999 for q in a[1:]) for a in motion.values())}
   delete_objects(added)
   print("BAKED",clip,report[clip],flush=True)
  assert set(grip_pose)==right_finger_names, (len(grip_pose),len(right_finger_names))
  for track in target.animation_data.nla_tracks: track.mute=False
  clear_pose(target); bpy.context.scene.frame_set(1)
  if OUT.exists(): shutil.rmtree(OUT)
  OUT.mkdir(parents=True)
  bpy.ops.export_scene.gltf(filepath=str(OUT/"scene.gltf"),export_format="GLTF_SEPARATE",export_animations=True,export_animation_mode="NLA_TRACKS",export_frame_range=False,export_force_sampling=True,export_skins=True,export_all_influences=True)
  scene=json.loads((OUT/"scene.gltf").read_text())
  image_uris=[]; renamed={}
  for image in scene.get("images",[]):
   if "uri" not in image: continue
   uri=image["uri"]
   if uri not in renamed:
    source=Path(unquote(uri)).name; safe=TEXTURES.get(source,source)
    assert safe in TEXTURES.values(), (uri,source)
    original=OUT/source; destination=OUT/safe
    if original.exists() and original!=destination: original.rename(destination)
    assert destination.is_file(), (uri,source,safe)
    renamed[uri]=safe
   image["uri"]=renamed[uri]; image_uris.append(image["uri"])
  (OUT/"scene.gltf").write_text(json.dumps(scene,separators=(",",":"))+"\n")
  assert all("%" not in uri and Path(uri).name==uri and (OUT/uri).is_file() for uri in image_uris), image_uris
  assert set(clipmeta)=={a["name"] for a in scene.get("animations",[])}
  weighted=set()
  for mesh in meshes:
   names={g.index:g.name for g in mesh.vertex_groups}
   for vertex in mesh.data.vertices:
    weighted.update(names[g.group] for g in vertex.groups if g.weight>1e-5)
  selects={
   "hair":lambda n:"Hair" in n,
   "ears":lambda n:"Ear" in n,
   "tail":lambda n:n.startswith("尾_"),
   "coat":lambda n:n.startswith("外套_") or n in ("Ctr_Belt_01","Ctr_L_ClavicleJac_01","Ctr_R_ClavicleJac_01"),
  }
  groups={}; chain_coverage={}
  for key,select in selects.items():
   bones={b for b in target.data.bones if select(b.name) and "錘" not in b.name and not b.name.endswith("_end")}
   chains=[]
   def emit(b):
    chain=[b]; cur=b
    while True:
     children=[c for c in cur.children if c in bones]
     if len(children)!=1: break
     cur=children[0]; chain.append(cur)
    chains.append([x.name for x in chain])
    for child in children if len(children)>1 else []: emit(child)
   for bone in target.data.bones:
    if bone in bones and bone.parent not in bones: emit(bone)
   groups[key]=chains
   included={name for chain in chains for name in chain}
   selected_weighted=sorted(b.name for b in bones if b.name in weighted)
   assert selected_weighted and set(selected_weighted)<=included, (key,selected_weighted)
   chain_coverage[key]={"bones":len(included),"weightedBones":selected_weighted,"chains":len(chains)}
  meta={"version":1,"roles":ROLES,"clips":clipmeta,"secondaryChains":groups,"itemSocket":{"node":ROLES["rightHand"],"translation":ITEM_SOCKET,"rotation":ITEM_SOCKET_ROTATION},"gripPose":grip_pose,"bodyHeight":height,"feetY":ground,"displayHeight":DISPLAY_HEIGHT}
  (OUT/"character.json").write_text(json.dumps(meta,ensure_ascii=False,indent=2)+"\n")
  (OUT/"bake-report.json").write_text(json.dumps({"sources":source_hashes,"clips":report,"secondaryChainCoverage":chain_coverage,"nativeBodyHeight":height,"feetY":ground,"displayHeight":DISPLAY_HEIGHT,"textureUris":image_uris},ensure_ascii=False,indent=2)+"\n")
  assert digest(ARCHIVE)==before
main()
