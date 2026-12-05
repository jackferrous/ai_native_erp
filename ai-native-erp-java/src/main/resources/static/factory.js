
(function(){
'use strict';

/* ==================== ERP 联动适配 ==================== */
// 静态文件预览无后端时走本地演示模式；后端部署时正常调用 /api/*
var OFFLINE = !!(window.location && String(window.location.pathname || '').indexOf('/static-html/') === 0);
function apiPost(url, body){
  if (OFFLINE) return Promise.resolve({ok:true, offline:true, data:body || {}});
  return fetch(url, {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify(body || {})})
    .then(function(r){ return r.json(); })
    .catch(function(){ return {ok:false, error:{message:'网络错误'}}; });
}
function apiGet(url){
  if (OFFLINE) return Promise.resolve({ok:true, data:{workorders:[]}});
  return fetch(url).then(function(r){ return r.json(); })
    .catch(function(){ return {ok:true, data:{workorders:[]}}; });
}
function linkLog(msg, kind){
  var box = document.getElementById('linkLog'); if(!box) return;
  var line = document.createElement('div');
  if(kind) line.className = kind;
  line.textContent = new Date().toLocaleTimeString('zh-CN', {hour12:false}) + ' ' + msg;
  box.insertBefore(line, box.firstChild);
  while(box.childNodes.length > 30) box.removeChild(box.lastChild);
}

/* ==================== 基础配置 ==================== */
var T = THREE;
var sceneEl = document.getElementById('scene');
var labelEl = document.getElementById('labels');
var W = sceneEl.clientWidth || window.innerWidth;
var H = sceneEl.clientHeight || window.innerHeight;

var scene = new T.Scene();
scene.background = new T.Color(0xe4edf2);
scene.fog = new T.Fog(0xe4edf2, 52, 115);

var camera = new T.PerspectiveCamera(38, W/H, 0.1, 300);
camera.position.set(23, 17, 25);

var renderer = new T.WebGLRenderer({antialias:true, powerPreference:'high-performance'});
renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
renderer.setSize(W, H);
renderer.shadowMap.enabled = true;
renderer.shadowMap.type = T.PCFSoftShadowMap;
renderer.outputEncoding = T.sRGBEncoding;
renderer.toneMapping = T.ACESFilmicToneMapping;
renderer.toneMappingExposure = 0.92;
sceneEl.appendChild(renderer.domElement);

var labelRenderer = new T.CSS2DRenderer();
labelRenderer.domElement.style.position = 'absolute';
labelRenderer.domElement.style.top = '0';
labelRenderer.domElement.style.left = '0';
labelRenderer.domElement.style.pointerEvents = 'none';
labelEl.appendChild(labelRenderer.domElement);
labelRenderer.setSize(W, H);

var controls = new T.OrbitControls(camera, renderer.domElement);
controls.target.set(0, 1.0, 0);
controls.enableDamping = true;
controls.dampingFactor = 0.075;
controls.minDistance = 15;
controls.maxDistance = 62;
controls.maxPolarAngle = Math.PI * 0.475;
controls.update();

/* ==================== 灯光 ==================== */
scene.add(new T.HemisphereLight(0xffffff, 0xbccad4, 0.6));

var sun = new T.DirectionalLight(0xfff3e0, 1.05);
sun.position.set(16, 26, 14);
sun.castShadow = true;
sun.shadow.mapSize.set(2048, 2048);
sun.shadow.camera.left = -24; sun.shadow.camera.right = 24;
sun.shadow.camera.top = 22; sun.shadow.camera.bottom = -22;
sun.shadow.camera.near = 1; sun.shadow.camera.far = 70;
sun.shadow.bias = -0.0006;
scene.add(sun);

var fill = new T.DirectionalLight(0xc9e6ff, 0.22);
fill.position.set(-16, 12, -12);
scene.add(fill);

/* ==================== 建模工具 ==================== */
function std(color, opts){
  var o = {color:color, roughness:0.72, metalness:0.06};
  if(opts) for(var k in opts) o[k] = opts[k];
  return new T.MeshStandardMaterial(o);
}
function box(parent, w,h,d, color, x,y,z, opts){
  var m = new T.Mesh(new T.BoxGeometry(w,h,d), std(color, opts));
  m.position.set(x,y,z); m.castShadow = true; m.receiveShadow = true;
  parent.add(m); return m;
}
function cyl(parent, rt,rb,h, color, x,y,z, seg, opts){
  var m = new T.Mesh(new T.CylinderGeometry(rt,rb,h, seg||20), std(color, opts));
  m.position.set(x,y,z); m.castShadow = true; m.receiveShadow = true;
  parent.add(m); return m;
}
function sphere(parent, r, color, x,y,z, opts){
  var m = new T.Mesh(new T.SphereGeometry(r, 20, 14), std(color, opts));
  m.position.set(x,y,z); m.castShadow = true; m.receiveShadow = true;
  parent.add(m); return m;
}
function roundedRectShape(w,d,r){
  var s = new T.Shape(), x = -w/2, y = -d/2;
  s.moveTo(x+r, y);
  s.lineTo(x+w-r, y); s.quadraticCurveTo(x+w, y, x+w, y+r);
  s.lineTo(x+w, y+d-r); s.quadraticCurveTo(x+w, y+d, x+w-r, y+d);
  s.lineTo(x+r, y+d); s.quadraticCurveTo(x, y+d, x, y+d-r);
  s.lineTo(x, y+r); s.quadraticCurveTo(x, y, x+r, y);
  return s;
}
function canvasTexture(draw, w, h){
  var c = document.createElement('canvas');
  c.width = w || 256; c.height = h || 256;
  draw(c.getContext('2d'), c.width, c.height);
  var t = new T.CanvasTexture(c);
  if(T.sRGBEncoding) t.encoding = T.sRGBEncoding;
  return t;
}
function tagStation(obj, id){
  obj.traverse(function(o){
    if(o.isMesh) o.userData.station = id;
  });
}

/* ==================== 地台 ==================== */
var world = new T.Group(); scene.add(world);

var baseGeo = new T.ExtrudeGeometry(roundedRectShape(31, 19, 1.0), {
  depth:0.62, bevelEnabled:true, bevelThickness:0.12, bevelSize:0.12,
  bevelSegments:2, curveSegments:6
});
baseGeo.rotateX(-Math.PI/2);
var base = new T.Mesh(baseGeo, std(0xcfc9b9, {roughness:0.9}));
base.position.y = -0.62;
base.receiveShadow = true; base.castShadow = true;
world.add(base);

box(world, 30.1, 0.06, 18.1, 0xf2eee4, 0, 0.05, 0, {roughness:0.95});
box(world, 30.4, 0.09, 0.16, 0x159c96, 0, 0.1, 8.94);
box(world, 30.4, 0.09, 0.16, 0x159c96, 0, 0.1, -8.94);
box(world, 0.16, 0.09, 18.1, 0x159c96, 14.94, 0.1, 0);
box(world, 0.16, 0.09, 18.1, 0x159c96, -14.94, 0.1, 0);

var grid = new T.GridHelper(29, 29, 0xd5cec0, 0xded8cb);
grid.position.y = 0.085;
grid.material.transparent = true;
grid.material.opacity = 0.55;
world.add(grid);

// 地面安全标线
var stripeTex = canvasTexture(function(ctx,w,h){
  ctx.fillStyle = '#f2c94c'; ctx.fillRect(0,0,w,h);
  ctx.fillStyle = '#2b3238';
  for(var x=-h; x<w+h; x+=34){
    ctx.beginPath(); ctx.moveTo(x,0); ctx.lineTo(x+16,0);
    ctx.lineTo(x+16+h,h); ctx.lineTo(x+h,h); ctx.closePath(); ctx.fill();
  }
}, 256, 64);
stripeTex.wrapS = stripeTex.wrapT = T.RepeatWrapping;
stripeTex.repeat.set(8,1);
var hazardMat = new T.MeshStandardMaterial({map:stripeTex, roughness:0.9});
[-4.9, -1.1].forEach(function(z){
  var hz = new T.Mesh(new T.PlaneGeometry(4.2, 0.45), hazardMat);
  hz.rotation.x = -Math.PI/2; hz.position.set(-3, 0.095, z);
  world.add(hz);
});

// 前侧虚线通道
var dashMat = new T.MeshBasicMaterial({color:0xe8b93f});
for(var dx=-12; dx<12; dx+=1.6){
  var dash = new T.Mesh(new T.PlaneGeometry(0.85, 0.09), dashMat);
  dash.rotation.x = -Math.PI/2; dash.position.set(dx, 0.096, 5.6);
  world.add(dash);
}

/* ==================== 滚筒输送线 ==================== */
var BELT_TOP = 1.58;
var belt = new T.Group(); world.add(belt);

// 机架：两侧槽钢 + 横梁，无皮带
[-1.32, 1.32].forEach(function(z){
  box(belt, 22.4, 0.26, 0.16, 0x6f7d89, 0, 1.33, z, {metalness:0.45, roughness:0.45});
  box(belt, 22.4, 0.07, 0.2, 0x2f9c99, 0, 1.5, z);
});
for(var lx=-10.5; lx<=10.5; lx+=2.6){
  box(belt, 0.16, 0.12, 2.68, 0x8795a0, lx, 1.24, 0, {metalness:0.4});
  box(belt, 0.2, 1.16, 0.2, 0xa0adb7, lx, 0.66, -1.18);
  box(belt, 0.2, 1.16, 0.2, 0xa0adb7, lx, 0.66, 1.18);
  box(belt, 0.68, 0.1, 2.6, 0x909da7, lx, 0.12, 0);
}

// 一排金属滚筒，顶部切线即产品承载面 BELT_TOP
var rollers = [];
var ROLLER_R = 0.145;
for(var rx=-10.95; rx<=10.95; rx+=0.56){
  var rg = new T.Group();
  rg.position.set(rx, BELT_TOP - ROLLER_R, 0);
  rg.rotation.x = Math.PI/2;
  belt.add(rg);
  var rr = cyl(rg, ROLLER_R, ROLLER_R, 2.42, 0xc8d3da, 0,0,0, 16,
    {metalness:0.62, roughness:0.32});
  // 滚筒两端轴承端盖
  cyl(rg, 0.155, 0.155, 0.07, 0x66737e, 0, 1.22, 0, 12, {metalness:0.5});
  cyl(rg, 0.155, 0.155, 0.07, 0x66737e, 0, -1.22, 0, 12, {metalness:0.5});
  rollers.push(rr);
}
// 驱动段（两端稍大的主动辊）
[-11.2, 11.2].forEach(function(dx){
  var dg = new T.Group(); dg.position.set(dx, BELT_TOP-0.19, 0);
  dg.rotation.x = Math.PI/2; belt.add(dg);
  rollers.push(cyl(dg, 0.19, 0.19, 2.5, 0x9aa8b3, 0,0,0, 18, {metalness:0.6, roughness:0.35}));
});

/* ==================== 工位 1：上料仓 ==================== */
var feed = new T.Group(); feed.position.set(-9.7, 0, 0); world.add(feed);
tagStation(feed, 'feed');
box(feed, 2.9, 0.22, 3.0, 0x6f7d88, 0, 0.16, 0);
[[-1.1,-1.1],[1.1,-1.1],[-1.1,1.1],[1.1,1.1]].forEach(function(p){
  box(feed, 0.16, 1.9, 0.16, 0x8a97a2, p[0], 1.12, p[1]);
});
var hopper = cyl(feed, 1.02, 0.38, 1.45, 0xa9dfe2, 0, 2.55, 0, 6, {
  transparent:true, opacity:0.42, roughness:0.15, metalness:0.05, side:T.DoubleSide
});
cyl(feed, 1.08, 1.08, 0.1, 0x2f9c99, 0, 3.32, 0, 6);
cyl(feed, 0.3, 0.3, 0.8, 0x9aa7b2, 0, 1.55, 0, 16);
box(feed, 1.5, 0.16, 0.6, 0x9aa7b2, 0.75, 1.3, 0);

var feedParts = [];
for(var i=0;i<7;i++){
  var fp = box(feed, 0.26,0.26,0.26, i%2 ? 0xe8b755 : 0x48bcb2,
    (Math.random()-0.5)*1.1, 2.1+Math.random()*0.85, (Math.random()-0.5)*1.0);
  fp.rotation.set(Math.random(),Math.random(),Math.random());
  feedParts.push({m:fp, phase:Math.random()*Math.PI*2});
}

/* ==================== 工位 2：机器人装配 ==================== */
var assembly = new T.Group(); world.add(assembly);
tagStation(assembly, 'assembly');

function createArm(x, z, color, phase){
  var root = new T.Group(); root.position.set(x, 0.12, z); assembly.add(root);
  cyl(root, 0.46, 0.54, 0.2, 0x66737e, 0, 0.1, 0);
  cyl(root, 0.33, 0.38, 0.78, color, 0, 0.58, 0);
  var yaw = new T.Group(); yaw.position.y = 0.98; root.add(yaw);
  cyl(yaw, 0.35, 0.35, 0.22, 0x46525d, 0, 0, 0);
  var shoulder = new T.Group(); shoulder.position.y = 0.13; yaw.add(shoulder);
  var su = box(shoulder, 0.26, 1.12, 0.3, color, 0, 0.56, 0);
  cyl(shoulder, 0.17, 0.17, 0.36, 0x3d4853, 0, 0, 0, 16).rotation.z = Math.PI/2;
  var elbow = new T.Group(); elbow.position.y = 1.12; shoulder.add(elbow);
  cyl(elbow, 0.15, 0.15, 0.32, 0x3d4853, 0, 0, 0, 16).rotation.z = Math.PI/2;
  box(elbow, 0.2, 0.84, 0.24, color, 0, 0.42, 0);
  var wrist = new T.Group(); wrist.position.y = 0.84; elbow.add(wrist);
  box(wrist, 0.32, 0.18, 0.32, 0x46525d, 0, 0.08, 0);
  var clawL = box(wrist, 0.09, 0.28, 0.12, 0xc8d2da, -0.17, -0.11, 0);
  var clawR = box(wrist, 0.09, 0.28, 0.12, 0xc8d2da, 0.17, -0.11, 0);
  return {root:root, yaw:yaw, shoulder:shoulder, elbow:elbow, wrist:wrist,
          clawL:clawL, clawR:clawR, phase:phase, dir:z<0?1:-1};
}
var armA = createArm(-4.1, -2.35, 0xe98e36, 0);
var armB = createArm(-1.9, 2.35, 0x2fa7a0, 1.9);

// 装配工作台与料盒
box(assembly, 2.6, 0.9, 1.0, 0x8e9aa5, -3.0, 0.56, -4.0);
box(assembly, 2.4, 0.08, 0.85, 0xd9e0e5, -3.0, 1.04, -4.0);
[-3.8,-3.0,-2.2].forEach(function(bx,bi){
  box(assembly, 0.6,0.3,0.55, [0xe8b755,0x4fbdb2,0x7fa6d4][bi], bx, 1.24, -4.0);
});

/* ==================== 工位 3：视觉质检 ==================== */
var qc = new T.Group(); qc.position.set(2.5, 0, 0); world.add(qc);
tagStation(qc, 'qc');
box(qc, 0.55, 2.15, 0.55, 0x2f9c99, 0, 2.55, -1.85);
box(qc, 0.55, 2.15, 0.55, 0x2f9c99, 0, 2.55, 1.85);
box(qc, 0.65, 0.36, 4.25, 0x237c7a, 0, 3.73, 0);
box(qc, 0.2, 0.62, 0.95, 0x263b40, 0.5, 4.12, 0);
var qcScreenTex = canvasTexture(function(ctx,w,h){
  ctx.fillStyle='#0e2b2a'; ctx.fillRect(0,0,w,h);
  ctx.fillStyle='#76efcf'; ctx.font='bold 34px sans-serif'; ctx.fillText('OK 99.2', 16, 62);
  ctx.fillStyle='#3d8f85'; ctx.fillRect(16,80,w-32,5);
}, 256, 128);
var qcScreen = new T.Mesh(new T.PlaneGeometry(0.86, 0.52),
  new T.MeshBasicMaterial({map:qcScreenTex}));
qcScreen.rotation.y = Math.PI/2; qcScreen.position.set(0.61, 4.12, 0);
qc.add(qcScreen);

var curtainMat = new T.MeshBasicMaterial({color:0x49d6e0, transparent:true, opacity:0.16,
  side:T.DoubleSide, depthWrite:false});
var curtain = new T.Mesh(new T.PlaneGeometry(3.6, 1.5), curtainMat);
curtain.rotation.y = Math.PI/2; curtain.position.set(0, 2.35, 0);
qc.add(curtain);
var scanLineMat = new T.MeshBasicMaterial({color:0xa9fff2, transparent:true, opacity:0.9,
  side:T.DoubleSide, depthWrite:false});
var scanLine = new T.Mesh(new T.PlaneGeometry(3.6, 0.055), scanLineMat);
scanLine.rotation.y = Math.PI/2; scanLine.position.set(0.02, 2.3, 0);
qc.add(scanLine);

/* ==================== 工位 4：自动包装 ==================== */
var pack = new T.Group(); pack.position.set(6.6, 0, -2.35); world.add(pack);
tagStation(pack, 'pack');
box(pack, 2.7, 2.05, 1.5, 0xf0b74d, 0, 1.05, 0);
box(pack, 2.75, 0.14, 1.55, 0xd9932c, 0, 2.12, 0);
box(pack, 1.9, 0.5, 0.08, 0x2d3b42, 0, 1.55, 0.78);
box(pack, 1.5, 0.22, 0.03, 0x69e0c0, 0, 1.6, 0.83);
var packArm = new T.Group(); packArm.position.set(0, 1.15, 0.8); pack.add(packArm);
box(packArm, 0.62, 0.42, 1.1, 0xd9932c, 0, 0, 0);
box(packArm, 0.75, 0.08, 0.18, 0x66737e, 0, 0, 0.52);
[-0.9,0,0.9].forEach(function(bx,bi){
  box(pack, 0.72, 0.42, 0.68, 0xc9a578, bx, 2.4, 0, {roughness:0.95});
});

/* ==================== 工位 5：成品出库 ==================== */
var output = new T.Group(); output.position.set(10.8, 0, 0); world.add(output);
tagStation(output, 'output');
box(output, 3.5, 0.22, 3.5, 0xb98d5d, 0, 0.2, 0, {roughness:0.95});
[-1.5,0,1.5].forEach(function(px){
  box(output, 0.28, 0.18, 3.5, 0x9c7249, px, 0.08, 0, {roughness:0.95});
});
box(output, 0.1, 0.55, 0.1, 0x2f9c99, -1.65, 0.52, -1.65);
box(output, 0.1, 0.55, 0.1, 0x2f9c99, -1.65, 0.52, 1.65);

var finished = [];
var finishedIndex = 0;
function addFinished(){
  if(finishedIndex >= 9){
    finished.forEach(function(f){ world.remove(f); });
    finished.length = 0; finishedIndex = 0;
  }
  var col = finishedIndex % 3, row = Math.floor(finishedIndex/3);
  var g = new T.Group();
  g.position.set(9.6 + col*1.15, 0.34, -1.1 + row*1.1);
  var b = box(g, 0.95,0.6,0.95, 0xd9b98a, 0,0.3,0, {roughness:0.95});
  box(g, 0.99,0.07,0.99, 0xc39c6a, 0,0.62,0, {roughness:0.95});
  box(g, 0.34,0.05,0.34, 0x45c9bb, 0,0.67,0);
  world.add(g);
  // 码垛落箱动画：从传送带高度平滑落到码垛位
  g.userData.dropFrom = 2.6;
  g.position.y = g.userData.dropFrom;
  finished.push(g); finishedIndex++;
}
/** 成品码垛落箱动画驱动 */
function updateFinishedDrop(dt){
  finished.forEach(function(f){
    if(f.userData.dropFrom && f.position.y > 0.34){
      f.position.y = Math.max(0.34, f.position.y - dt * 6.5);
      if(f.position.y <= 0.34) f.userData.dropFrom = 0;
    }
  });
}

/* ==================== 装饰：控制室 / 工人 / 绿植 ==================== */
var deco = new T.Group(); world.add(deco);

// 控制室
var office = new T.Group(); office.position.set(-10.5, 0, -6.2); deco.add(office);
box(office, 4.4, 0.2, 3.0, 0x8e9aa5, 0, 0.12, 0);
box(office, 4.3, 0.12, 2.9, 0xbfd9e0, 0, 2.5, 0);
var glassMat = std(0x9fd4dd, {transparent:true, opacity:0.32, roughness:0.1, side:T.DoubleSide});
[[0,-1.45],[0,1.45]].forEach(function(p){
  var wall = new T.Mesh(new T.PlaneGeometry(4.3,2.3), glassMat);
  wall.position.set(p[0], 1.35, p[1]); office.add(wall);
});
[[-2.15,0],[2.15,0]].forEach(function(p){
  var wall = new T.Mesh(new T.PlaneGeometry(2.9,2.3), glassMat);
  wall.rotation.y = Math.PI/2; wall.position.set(p[0], 1.35, p[1]); office.add(wall);
});
box(office, 0.08, 2.2, 1.0, 0x2f9c99, -2.17, 1.25, 0.7);
box(office, 1.6, 0.1, 0.7, 0xd9e0e5, -0.6, 0.9, -0.6);
box(office, 0.7, 0.55, 0.08, 0x1e3439, -0.6, 1.25, -0.9);

// 工人
function createWorker(x,z,shirt,phase){
  var g = new T.Group(); g.position.set(x,0,z); deco.add(g);
  cyl(g, 0.19, 0.24, 0.72, shirt, 0,0.45,0);
  sphere(g, 0.2, 0xf1c9a4, 0,0.98,0);
  cyl(g, 0.23, 0.23, 0.13, 0xf2c94c, 0,1.13,0);
  box(g, 0.34,0.06,0.1, 0xf2c94c, 0,1.09,0.17);
  return {g:g, phase:phase, baseY:0};
}
var workers = [
  createWorker(-6.4, 2.6, 0x4a90c9, 0),
  createWorker(4.6, -3.1, 0xe07b5d, 1.4),
  createWorker(11.9, 3.0, 0x4a90c9, 2.7)
];

// 绿植
[[-13,-6],[13,-6.5],[13,6.5],[-13,6.5]].forEach(function(p,pi){
  var g = new T.Group(); g.position.set(p[0],0,p[1]); deco.add(g);
  cyl(g, 0.3,0.24,0.45, 0xd08a5e, 0,0.24,0);
  sphere(g, 0.48, 0x5aa86b, 0,0.82,0);
  sphere(g, 0.3, 0x72bd7f, -0.3,0.7,0.16);
  sphere(g, 0.28, 0x4e9961, 0.28,0.74,-0.12);
});

// 纸箱堆
[[-13.2,3.4],[-12.1,3.6],[-13.2,4.6]].forEach(function(p,pi){
  box(deco, 1.0,0.85,1.0, 0xc59a6d, p[0],0.45+ (pi===2?0.86:0), p[1], {roughness:0.95});
});

/* ==================== 场景标签 ==================== */
var stationLabels = {};
var worldLabelObjs = {};   // 主场景工位标签对象（随 world 显隐）
function addLabel(id, name, en, x, y, z){
  var el = document.createElement('div');
  el.className = 'scene-label';
  el.innerHTML = '<span class="dot"></span><span class="txt">'+name+'</span><span class="en">'+en+'</span>';
  el.addEventListener('click', function(){ showInfo(id); });
  var obj = new T.CSS2DObject(el);
  obj.position.set(x,y,z);
  scene.add(obj);
  stationLabels[id] = el;
  worldLabelObjs[id] = obj;
}
addLabel('feed', '上料仓', 'FEED', -9.7, 4.2, 0);
addLabel('assembly', '机器人装配', 'ASSEMBLY', -3.0, 4.5, 0);
addLabel('qc', '视觉质检', 'QC', 2.5, 4.9, 0);
addLabel('pack', '自动包装', 'PACK', 6.6, 3.5, -1.2);
addLabel('output', '成品出库', 'OUTPUT', 10.8, 2.2, 0);

/* ==================== 产品流转 ==================== */
var products = [];
var spawnTimer = 0;
var outputCount = 0;
var simTime = 0;
var PRODUCT_SPEED = 2.15;
var SPAWN_INTERVAL = 1.85;

function createProduct(){
  var g = new T.Group();
  box(g, 0.9,0.38,0.9, 0xf4f1e8, 0,0.19,0, {roughness:0.6});
  box(g, 0.76,0.06,0.76, 0xd8d3c6, 0,0.4,0);
  var core = box(g, 0.42,0.3,0.42, 0x45d6c6, 0,0.58,0,
    {emissive:0x1b8f85, emissiveIntensity:0.4});
  core.visible = false; core.scale.setScalar(0.01);
  var shell = new T.Mesh(new T.BoxGeometry(1.1,0.86,1.1),
    new T.MeshStandardMaterial({color:0xd9b98a, transparent:true, opacity:0.5, roughness:0.95}));
  shell.position.y = 0.43; shell.visible = false; shell.castShadow = true;
  g.add(shell);
  scene.add(g);
  return {g:g, x:-11.3, core:core, shell:shell, coreShown:false,
          packed:false, packTime:-99, scanned:false};
}
function clearProducts(){
  products.forEach(function(p){ scene.remove(p.g); });
  products.length = 0;
}

/* ==================== 工位说明 ==================== */
var INFO = {
  feed:{n:'01', name:'原料上料仓', en:'MATERIAL FEED',
    desc:'六角振动料仓按节拍释放壳体与芯片组件，经滑槽落到主传送带。料位传感器自动补料，保证后续工位不断流。',
    stats:[['上料节拍','12 件/分'],['供料准确率','99.9%']]},
  assembly:{n:'02', name:'机器人装配', en:'ROBOTIC ASSEMBLY',
    desc:'两台六轴协作机器人交替取件、对位与压装，完成核心模组装配。力控反馈实时校正装配偏差。',
    stats:[['装配节拍','8.5 秒/件'],['一次合格率','99.4%']]},
  qc:{n:'03', name:'AI 视觉质检', en:'AI VISION QC',
    desc:'扫描光幕配合工业相机采集多角度图像，边缘模型在 0.4 秒内完成缺陷判定，不良品自动分流。',
    stats:[['检测耗时','0.4 秒/件'],['识别准确率','99.2%']]},
  pack:{n:'04', name:'自动包装', en:'AUTO PACKAGING',
    desc:'包装机根据产品尺寸自动取箱、套盒并贴标，伺服推杆将成品推送至出库区，全程无需人工干预。',
    stats:[['包装节拍','10 件/分'],['耗材损耗','0.6%']]},
  output:{n:'05', name:'成品出库', en:'FINISHED OUTPUT',
    desc:'成品按 3×3 码垛于托盘，人工叉车转运至成品仓。码垛计数与上层 WMS 系统实时同步。',
    stats:[['码垛容量','9 件/托'],['出库同步','实时']]}
};
var activeStation = null;
function showInfo(id){
  var d = INFO[id]; if(!d) return;
  activeStation = id;
  document.getElementById('infoKicker').textContent = 'STATION ' + d.n;
  document.getElementById('infoName').textContent = d.name;
  document.getElementById('infoEn').textContent = d.en;
  document.getElementById('infoDesc').textContent = d.desc;
  var html = '';
  d.stats.forEach(function(s){
    html += '<div class="stat"><span>'+s[0]+'</span><b>'+s[1]+'</b></div>';
  });
  document.getElementById('infoStats').innerHTML = html;
  document.getElementById('infoCard').classList.add('show');
  Object.keys(stationLabels).forEach(function(k){
    stationLabels[k].dataset.active = (k===id) ? '1' : '0';
  });
}
/** 数据驱动工位（按产线 stations 生成）的点击说明：由 station.type 匹配预置模板并带入真实名称 */
function showStationInfo(s, idx){
  var ty = s.type || '';
  var kind = STATION_KIND[ty] || 'output';
  var d = INFO[kind] || INFO.output;
  var name = s.name || s.id || ('工位' + (idx + 1));
  document.getElementById('infoKicker').textContent = 'STATION ' + (s.id || ('0' + (idx + 1)));
  document.getElementById('infoName').textContent = name;
  document.getElementById('infoEn').textContent = (ty || kind).toUpperCase();
  document.getElementById('infoDesc').textContent = '【' + name + '】' + d.desc;
  var html = '';
  d.stats.forEach(function(x){ html += '<div class="stat"><span>'+x[0]+'</span><b>'+x[1]+'</b></div>'; });
  if(s.duration_sec != null) html += '<div class="stat"><span>标准工时</span><b>'+s.duration_sec+' 秒</b></div>';
  document.getElementById('infoStats').innerHTML = html;
  document.getElementById('infoCard').classList.add('show');
  activeStation = kind;
  Object.keys(stationLabels).forEach(function(k){ stationLabels[k].dataset.active = (k===kind)?'1':'0'; });
}
function hideInfo(){
  document.getElementById('infoCard').classList.remove('show');
  activeStation = null;
  Object.keys(stationLabels).forEach(function(k){ stationLabels[k].dataset.active = '0'; });
}
document.getElementById('infoClose').addEventListener('click', hideInfo);
document.querySelectorAll('.legend-item').forEach(function(b){
  b.addEventListener('click', function(){ showInfo(b.dataset.station); });
});

/* ==================== 点击设备拾取 ==================== */
var raycaster = new T.Raycaster();
var mouse = new T.Vector2();
var downPos = null;
renderer.domElement.addEventListener('pointerdown', function(e){ downPos = {x:e.clientX,y:e.clientY}; });
renderer.domElement.addEventListener('pointerup', function(e){
  if(!downPos) return;
  if(Math.abs(e.clientX-downPos.x) > 5 || Math.abs(e.clientY-downPos.y) > 5){ downPos=null; return; }
  downPos = null;
  var rect = renderer.domElement.getBoundingClientRect();
  mouse.x = ((e.clientX-rect.left)/rect.width)*2 - 1;
  mouse.y = -((e.clientY-rect.top)/rect.height)*2 + 1;
  raycaster.setFromCamera(mouse, camera);
  var hits = raycaster.intersectObjects(world.children, true);
  // 判断对象及其祖先是否可见（Raycaster 默认不检查 visible）
  function visibleInTree(o){
    var cur = o;
    while(cur){ if(cur.visible === false) return false; cur = cur.parent; }
    return true;
  }
  for(var i=0;i<hits.length;i++){
    if(!visibleInTree(hits[i].object)) continue;
    var id = hits[i].object.userData.station;
    if(id){ showInfo(id); return; }
    // 数据驱动工位：按 stationIndex 找到当前主产线对应工位
    var si = hits[i].object.userData.stationIndex;
    if(si != null && selectedPipelines.length && selectedPipelines[0].stations){
      var sts = selectedPipelines[0].stations;
      if(sts[si]){ showStationInfo(sts[si], si); return; }
    }
  }
  hideInfo();
});

/* ==================== UI 控制 ==================== */
var running = true;
var speedMul = 1;
var camGoal = null;
var targetGoal = new T.Vector3(0,1.0,0);

/* ==================== 多流水线并行查看（按各产线真实工位数据渲染） ==================== */
var pipelinePicker = document.getElementById('pipelinePicker');
var pipelineClones = [];       // 额外产线的场景组及标签
var miniFlows = [];            // 并行产线上的流动物料（每条产线一组，animate 中驱动）
var selectedPipelines = [];    // 当前勾选的产线（第 0 条为主场景）
var pipelineList = [];
var primaryId = null;          // 主场景产线 ID：由用户点击/URL 首参决定，切换勾选不丢失
var pickOrder = [];            // 用户勾选产线的先后顺序（最近勾选的排最后），用于主场景被取消时合理降级
var primaryBanner = null;
var emptyHint = null;          // 空选择提示（复用，避免重复追加）
var LINE_GAP = 22;             // 多条产线沿 z 轴的间距

// 工位类型 → 主场景工位 / 显示色（接口 type 与内置工位的映射）
// 补全所有常见产线编排组件类型，避免未知类型一律 fallback 到 output 导致视觉错乱
var STATION_KIND = {
  feeder:'feed', feed:'feed', loading:'feed', raw:'feed', input:'feed',
  robot_arm:'assembly', assembly:'assembly', welding:'assembly', injection:'assembly',
  worker:'assembly', worker_station:'assembly', agv:'assembly',
  vision:'qc', qc:'qc', inspection:'qc', sensor:'qc', test:'qc', check:'qc',
  packer:'pack', pack:'pack', warehouse:'pack', storage:'pack',
  output:'output', conveyor:'output', shipping:'output', finished:'output'
};
var STATION_COLOR = {
  feeder:0x2f9c99, feed:0x2f9c99, loading:0x2f9c99, raw:0x2f9c99, input:0x2f9c99,
  robot_arm:0xe98e36, assembly:0x4a90c9, welding:0xe07b5d, injection:0xe07b5d,
  worker:0x7fa6d4, worker_station:0x7fa6d4, agv:0x7fa6d4,
  vision:0x49d6e0, qc:0x49d6e0, inspection:0x49d6e0, sensor:0x49d6e0,
  test:0x49d6e0, check:0x49d6e0,
  packer:0xf0b74d, pack:0xe8b93f, warehouse:0xc9a578, storage:0xc9a578,
  output:0x5aa86b, conveyor:0x8795a0, shipping:0x5aa86b, finished:0x5aa86b
};

function makeBanner(html, cls, x, y, z){
  var el = document.createElement('div');
  el.className = 'scene-label ' + cls;
  el.innerHTML = html;
  var obj = new T.CSS2DObject(el);
  obj.position.set(x, y, z);
  scene.add(obj);
  return obj;
}
/** 递归释放 Three.js 几何体与材质，避免反复切换产线造成显存泄漏 */
function disposeGroup(group){
  if(!group || !group.traverse) return;
  group.traverse(function(o){
    if(o.geometry && o.geometry.dispose) o.geometry.dispose();
    if(o.material){
      var mats = Array.isArray(o.material) ? o.material : [o.material];
      mats.forEach(function(m){ if(m && m.dispose) m.dispose(); });
    }
  });
}
function clearPipelineClones(){
  pipelineClones.forEach(function(c){
    scene.remove(c.group);
    disposeGroup(c.group);
    c.labels.forEach(function(l){
      if(l.element && l.element.parentNode) l.element.parentNode.removeChild(l.element);
      scene.remove(l);
    });
  });
  pipelineClones.length = 0;
  miniFlows.length = 0;
}

/**
 * 按工位类型生成一台工位设备模型（主场景与并行产线共用，保证视觉一致）。
 * g: 已定位到目标 x/z 的父 Group；ty: 接口 station.type；col: 主题色。
 */
function buildStationDevice(g, ty, col){
  box(g, 2.3, 0.16, 2.7, 0x6f7d88, 0, 0.12, 0);
  if(ty === 'feeder' || ty === 'feed' || ty === 'loading' || ty === 'raw' || ty === 'input'){
    cyl(g, 0.85, 0.32, 1.15, 0xa9dfe2, 0, 1.8, 0, 6,
      {transparent:true, opacity:0.52, roughness:0.15, side:T.DoubleSide});
    cyl(g, 0.9, 0.9, 0.07, col, 0, 2.4, 0, 6);
  } else if(ty === 'robot_arm' || ty === 'assembly' || ty === 'welding' || ty === 'injection'
      || ty === 'worker' || ty === 'worker_station' || ty === 'agv'){
    cyl(g, 0.34, 0.4, 0.75, col, 0, 0.62, 0, 12);
    box(g, 1.25, 0.18, 0.22, col, 0.5, 1.18, 0);
    box(g, 0.2, 0.4, 0.2, 0x66737e, 1.0, 0.92, 0);
  } else if(ty === 'vision' || ty === 'qc' || ty === 'inspection' || ty === 'sensor'
      || ty === 'test' || ty === 'check'){
    box(g, 0.38, 1.8, 0.38, col, 0, 1.42, -1.0);
    box(g, 0.38, 1.8, 0.38, col, 0, 1.42, 1.0);
    box(g, 0.5, 0.25, 2.4, col, 0, 2.42, 0);
    box(g, 0.08, 0.06, 1.9, 0x8dffb0, 0.05, 2.1, 0,
      {emissive:0x2f9c99, emissiveIntensity:0.5});
  } else if(ty === 'packer' || ty === 'pack' || ty === 'warehouse' || ty === 'storage'){
    box(g, 1.8, 1.35, 1.3, col, 0, 0.8, 0);
    box(g, 1.9, 0.12, 1.4, 0xd9932c, 0, 1.52, 0);
  } else {
    // conveyor / output / shipping / finished 及未知类型
    box(g, 1.6, 1.1, 1.3, col, 0, 0.66, 0);
    box(g, 1.7, 0.12, 1.4, 0x66737e, 0, 1.28, 0);
  }
}

/** 主场景数据驱动的工位对象（按主产线 stations 生成，切换产线时整体替换） */
var primaryStations = [];   // {group, label}
function clearPrimaryStations(){
  primaryStations.forEach(function(o){
    if(o.group && o.group.parent){ o.group.parent.remove(o.group); disposeGroup(o.group); }
    if(o.label){
      if(o.label.element && o.label.element.parentNode) o.label.element.parentNode.removeChild(o.label.element);
      scene.remove(o.label);
    }
  });
  primaryStations.length = 0;
}
/**
 * 让主高保真场景按选中产线的工位数据重建：隐藏内置 5 工位模型，
 * 再按 stations 数量/类型/名称在传送带上生成真实工位（彻底解决「选任意产线都是同一条线」）。
 */
function applyPipelineToWorld(p){
  if(!p) return;
  var sts = p.stations || [];
  // 1) 隐藏内置固定工位及其标签（它们只作为无产线时的静态展示）
  var groups = {feed:feed, assembly:assembly, qc:qc, pack:pack, output:output};
  Object.keys(groups).forEach(function(k){
    groups[k].visible = false;
    if(worldLabelObjs[k]) worldLabelObjs[k].visible = false;
  });
  // 2) 清除上一次主产线工位，按当前数据重建
  clearPrimaryStations();
  var n = sts.length;
  sts.forEach(function(s, i){
    var x = n === 1 ? 0 : (-10.4 + 20.8 * i / (n - 1));
    var col = STATION_COLOR[s.type] || 0x7fa6d4;
    var g = new T.Group(); g.position.set(x, 0, 0); world.add(g);
    buildStationDevice(g, s.type || '', col);
    g.traverse(function(o){ if(o.isMesh) o.userData.stationIndex = i; });
    var el = document.createElement('div');
    el.className = 'scene-label mini-station-label';
    el.innerHTML = '<span class="dot"></span><span class="txt">' +
      (s.name || s.id || ('工位' + (i + 1))) + '</span><span class="en">' + (s.type || 'STATION') + '</span>';
    el.style.pointerEvents = 'auto';
    el.style.cursor = 'pointer';
    (function(station, index){
      el.addEventListener('click', function(){ showStationInfo(station, index); });
    })(s, i);
    var lbl = new T.CSS2DObject(el);
    lbl.position.set(x, 3.1, 0);
    scene.add(lbl);
    primaryStations.push({group:g, label:lbl});
  });
  if(!primaryBanner) primaryBanner = makeBanner('', 'pipeline-primary-banner', 0, 6.8, 0);
  primaryBanner.element.innerHTML = '<span class="dot"></span><span class="txt">' +
    (p.name || p.pipeline_id) + '</span><span class="en">' + n +
    ' 工位 · 主场景（按 stations 数据渲染 · 可点击工位查看说明）</span>';
  primaryBanner.visible = true;
}
/** 按产线数据生成一条精简产线（额外产线，数量/类型/名称均来自接口） */
function buildMiniLine(p, slot){
  var group = new T.Group();
  var z = -LINE_GAP * slot;
  group.position.set(0, 0, z);
  scene.add(group);
  var labels = [];
  var sts = p.stations || [];

  var baseGeo = new T.ExtrudeGeometry(roundedRectShape(30, 9.6, 0.8), {
    depth:0.4, bevelEnabled:true, bevelThickness:0.08, bevelSize:0.08,
    bevelSegments:2, curveSegments:5
  });
  baseGeo.rotateX(-Math.PI/2);
  var base = new T.Mesh(baseGeo, std(0xd8d2c4, {roughness:0.92}));
  base.position.y = -0.4; base.receiveShadow = true; group.add(base);
  box(group, 29.4, 0.05, 9.2, 0xf2eee4, 0, 0.03, 0, {roughness:0.95});
  box(group, 29.4, 0.07, 0.12, 0x159c96, 0, 0.07, 4.55);
  box(group, 29.4, 0.07, 0.12, 0x159c96, 0, 0.07, -4.55);
  box(group, 23.5, 0.12, 1.85, 0x8795a0, 0, 1.18, 0, {metalness:0.4});
  box(group, 23.5, 0.05, 1.9, 0x2f9c99, 0, 1.28, 0);

  var n = sts.length;
  sts.forEach(function(s, i){
    var x = n === 1 ? 0 : (-10.4 + 20.8 * i / (n - 1));
    var col = STATION_COLOR[s.type] || 0x7fa6d4;
    var g = new T.Group(); g.position.set(x, 0, 0); group.add(g);
    buildStationDevice(g, s.type || '', col);
    var el = document.createElement('div');
    el.className = 'scene-label mini-station-label';
    el.innerHTML = '<span class="dot"></span><span class="txt">' +
      (s.name || s.id || ('工位' + (i + 1))) + '</span><span class="en">' + (s.type || 'STATION') + '</span>';
    var lbl = new T.CSS2DObject(el);
    lbl.position.set(x, 3.1, z);
    scene.add(lbl); labels.push(lbl);
  });

  // 并行产线的流动物料：4 个物料盒沿传送带循环移动，让每条产线都有 3D 动画
  var flow = [];
  for(var f = 0; f < 4; f++){
    var fg = new T.Group();
    var bodyMat = std(0xf4f1e8, {roughness:0.6});
    var body = new T.Mesh(new T.BoxGeometry(0.62, 0.3, 0.62), bodyMat);
    body.position.y = 0.15; body.castShadow = true; fg.add(body);
    var coreMat = std(0x45d6c6, {emissive:0x1b8f85, emissiveIntensity:0.5});
    var core = new T.Mesh(new T.BoxGeometry(0.3, 0.22, 0.3), coreMat);
    core.position.y = 0.4; fg.add(core);
    fg.position.set(-11.7 + f * 6.2, 1.34, 0);
    group.add(fg);
    flow.push({g:fg, core:core, offset:f * 6.2, phase:Math.random() * Math.PI * 2});
  }
  miniFlows.push({flow:flow, z:z, active:!p.status || p.status === 'active'});

  var banner = makeBanner('<span class="txt">' + (p.name || p.pipeline_id) +
    '</span><span class="en">' + n + ' 工位 · ' + (p.status || '') + '</span>',
    'pipeline-mini-banner', 0, 5.2, z);
  labels.push(banner);
  return {group:group, labels:labels, pipeline:p, z:z};
}
function focusPipeline(index){
  var z = index === 0 ? 0 : -LINE_GAP * index;
  camGoal = new T.Vector3(23, 17, 25 + z);
  targetGoal = new T.Vector3(0, 1.0, z);
}
function renderPipelineClones(){
  clearPipelineClones();
  var count = selectedPipelines.length;
  world.visible = count > 0;
  if(primaryBanner) primaryBanner.visible = count > 0;
  if(!count){
    clearPrimaryStations();
    // 复用单一提示节点，避免每次渲染重复追加
    if(pipelinePicker){
      if(!emptyHint){
        emptyHint = document.createElement('div');
        emptyHint.style.cssText = 'opacity:.7;font-size:11px;margin-top:4px';
        emptyHint.textContent = '未选择产线，场景已隐藏';
      }
      if(!emptyHint.parentNode) pipelinePicker.appendChild(emptyHint);
    }
    return;
  }
  if(emptyHint && emptyHint.parentNode) emptyHint.parentNode.removeChild(emptyHint);
  // 确保主产线始终排在第一位（以 primaryId 为准，勾选顺序不影响主场景）
  if(primaryId){
    var pi = -1;
    for(var s=0; s<selectedPipelines.length; s++){
      if(selectedPipelines[s].pipeline_id === primaryId){ pi = s; break; }
    }
    if(pi > 0){ selectedPipelines.unshift(selectedPipelines.splice(pi,1)[0]); }
  }
  applyPipelineToWorld(selectedPipelines[0]);
  for(var i = 1; i < count; i++) pipelineClones.push(buildMiniLine(selectedPipelines[i], i));
  if(count > 1){
    var span = LINE_GAP * (count - 1);
    camGoal = new T.Vector3(32, 24, 25 - span / 2);
    targetGoal = new T.Vector3(0, 1.0, -span / 2);
  } else {
    focusPipeline(0);
  }
}
/** 依勾选框收集产线；主产线被取消时降级到用户最近勾选的那条（而非列表第一条） */
function syncPicker(){
  var checkedIds = [];
  if(pipelinePicker){
    Array.prototype.forEach.call(pipelinePicker.querySelectorAll('input[data-pid]'), function(cb){
      if(cb.checked) checkedIds.push(cb.getAttribute('data-pid'));
    });
  }
  // 同步勾选顺序：新勾选的追加到末尾并置为最近操作
  pickOrder = pickOrder.filter(function(pid){ return checkedIds.indexOf(pid) >= 0; });
  checkedIds.forEach(function(pid){ if(pickOrder.indexOf(pid) < 0) pickOrder.push(pid); });
  var picked = pipelineList.filter(function(p){ return checkedIds.indexOf(p.pipeline_id) >= 0; });
  var stillThere = picked.some(function(p){ return p.pipeline_id === primaryId; });
  if(!stillThere){
    // 取用户最近勾选且仍在选中列表中的产线作为新主场景
    var fallback = null;
    for(var i = pickOrder.length - 1; i >= 0; i--){
      if(checkedIds.indexOf(pickOrder[i]) >= 0){ fallback = pickOrder[i]; break; }
    }
    primaryId = fallback || (picked.length ? picked[0].pipeline_id : null);
  }
  selectedPipelines = picked;
  renderPipelineClones();
}
function loadPipelines(){
  if(OFFLINE){
    if(pipelinePicker) pipelinePicker.innerHTML = '<label><input type="checkbox" checked> 演示产线（静态预览）</label>';
    return;
  }
  apiGet('/api/v1/pipelines?page=1&page_size=100').then(function(r){
    pipelineList = ((r.data && r.data.items) || []).filter(function(p){ return p.status !== 'disabled'; });
    if(!pipelinePicker) return;
    if(!pipelineList.length){ pipelinePicker.innerHTML = '<label style="opacity:.7">暂无可用产线</label>'; return; }
    // 默认选 active 产线作为主场景（完整动画），其余可勾选并行查看
    var def = pipelineList.filter(function(p){ return p.status === 'active'; })[0] || pipelineList[0];
    // 支持 URL 参数 ?lines=ID1,ID2 预选（便于分享指定产线组合）
    var qm = location.search.match(/[?&]lines=([^&]+)/);
    var wanted = qm ? decodeURIComponent(qm[1]).split(',') : null;
    if(wanted && wanted.length){
      // 按参数顺序预选：第一个即主场景
      selectedPipelines = wanted.map(function(pid){
        return pipelineList.filter(function(p){ return p.pipeline_id === pid; })[0];
      }).filter(Boolean);
      if(!selectedPipelines.length) selectedPipelines = [def];
    } else {
      selectedPipelines = [def];
    }
    // 主场景以 URL 首参 / 默认产线为准，独立记录，勾选切换不丢失
    primaryId = selectedPipelines.length ? selectedPipelines[0].pipeline_id : null;
    pickOrder = selectedPipelines.map(function(p){ return p.pipeline_id; });
    pipelinePicker.innerHTML = pipelineList.map(function(p){
      var checked = selectedPipelines.indexOf(p) >= 0 ? 'checked' : '';
      var sts = p.stations || [];
      return '<div style="padding:3px 0"><label style="cursor:pointer">' +
        '<input type="checkbox" data-pid="' + p.pipeline_id + '" ' + checked + '> ' +
        '<a href="javascript:void(0)" data-focus="' + p.pipeline_id + '" style="text-decoration:none">' +
        (p.name || p.pipeline_id) + '</a> <span style="opacity:.55">' + sts.length +
        ' 工位 · ' + (p.status || '') + '</span></label></div>';
    }).join('');
    pipelinePicker.querySelectorAll('input[type=checkbox]').forEach(function(cb){
      cb.addEventListener('change', syncPicker);
    });
    // 点击产线名称 = 单选聚焦该产线（只勾选这一条并设为主场景）；
    // 多产线并行请勾选多条 checkbox。职责分离，避免「点名称却还叠加别的线」的困惑。
    pipelinePicker.querySelectorAll('a[data-focus]').forEach(function(a){
      a.addEventListener('click', function(){
        var pid = a.getAttribute('data-focus');
        var target = pipelineList.filter(function(p){ return p.pipeline_id === pid; })[0];
        if(!target) return;
        pipelinePicker.querySelectorAll('input[data-pid]').forEach(function(cb){
          cb.checked = (cb.getAttribute('data-pid') === pid);
        });
        primaryId = pid;               // 显式设为主场景
        syncPicker();                  // renderPipelineClones 会按 primaryId 置顶
        focusPipeline(0);
      });
    });
    renderPipelineClones();
  }).catch(function(){
    if(pipelinePicker) pipelinePicker.innerHTML = '<label style="opacity:.7">产线加载失败</label>';
  });
}
loadPipelines();

/* ---------- 工单 / 工位事件联动 ---------- */
var STATION_MAP = {
  feed:['S1','原料上料'], assembly:['S2','机器人装配'], qc:['S3','视觉质检'],
  pack:['S4','自动包装'], output:['S5','成品出库']
};
var fired = {}, batchActive = false, currentWo = null, pendingWos = [];
var woSelect = document.getElementById('woSelect');
var completeBtn = document.getElementById('completeBtn');

function resetBatch(){
  fired = {}; batchActive = false;
  if(completeBtn) completeBtn.disabled = true;
}
function fireStation(id){
  if(!batchActive || fired[id]) return;
  var m = STATION_MAP[id]; if(!m) return;
  fired[id] = true;
  linkLog(m[0] + ' ' + m[1] + ' 完成', 'ok');
  apiPost('/api/factory/station_event', {
    station:m[0], action:'complete',
    workorder_id:currentWo ? currentWo.workorder_id : '-',
    message:m[1] + ' 工序完成'
  });
  if(id === 'output'){
    if(completeBtn) completeBtn.disabled = false;
    linkLog('批次生产完成，可点击「完工入库」', 'ok');
  }
}
function loadWorkorders(){
  return apiGet('/api/factory/line').then(function(r){
    // 后端工单状态为中文「待生产」，兼容历史 pending / scheduled 取值
    pendingWos = ((r.data && r.data.workorders) || []).filter(function(w){
      var s = w.status || '';
      return s === '待生产' || s === 'pending' || s === 'scheduled' || s === '已排产';
    });
    if(!woSelect) return;
    woSelect.innerHTML = '<option value="">— 选择待生产工单 —</option>' + pendingWos.map(function(w){
      return '<option value="' + w.workorder_id + '">' + w.workorder_id + ' · ' + w.product_id + ' × ' + w.qty + '</option>';
    }).join('');
    if(pendingWos.length){ woSelect.value = pendingWos[0].workorder_id; currentWo = pendingWos[0]; }
    else currentWo = null;
    if(OFFLINE) linkLog('静态预览模式：使用本地演示工单', '');
  });
}
function doStart(wo){
  currentWo = wo; batchActive = true; running = true;
  if(playBtn){ playBtn.textContent = '暂停'; }
  var st = document.getElementById('statusText'); if(st) st.textContent = '运行中';
  var pulse = document.getElementById('pulse'); if(pulse) pulse.classList.remove('paused');
  linkLog('工单 ' + wo.workorder_id + ' 投产，数量 ' + wo.qty, 'ok');
  apiPost('/api/factory/station_event', {
    station:'LINE', action:'start', workorder_id:wo.workorder_id, message:'流水线启动'
  });
}
function startBtnHandler(){
  if(batchActive){ linkLog('批次已投产，请勿重复点击', 'err'); return; }
  clearProducts(); spawnTimer = 0; outputCount = 0; finishedIndex = 0;
  finished.forEach(function(f){ world.remove(f); }); finished.length = 0;
  simTime = 0; resetBatch();
  var chosen = pendingWos.filter(function(w){ return w.workorder_id === (woSelect && woSelect.value); })[0];
  if(chosen) return doStart(chosen);
  if(OFFLINE) return doStart({workorder_id:'DEMO-' + Date.now().toString(36).toUpperCase(), product_id:'P001', qty:60});
  linkLog('无工单，自动创建演示工单…');
  apiPost('/api/factory/demo_order', {product_id:'P001', qty:60}).then(function(r){
    if(r.ok) loadWorkorders().then(function(){ doStart(r.data); });
    else linkLog('创建工单失败', 'err');
  });
}
function completeBtnHandler(){
  if(!currentWo){ linkLog('无工单可完工', 'err'); return; }
  if(OFFLINE){ linkLog('静态预览模式：完工入库已模拟（不写库）', 'ok'); completeBtn.disabled = true; return; }
  apiPost('/api/production/complete', {workorder_id:currentWo.workorder_id}).then(function(r){
    if(r.ok){
      linkLog('工单 ' + currentWo.workorder_id + ' 已完工，触发库存入库事件', 'ok');
      completeBtn.disabled = true; loadWorkorders();
    } else linkLog('完工失败：' + ((r.error && r.error.message) || '未知错误'), 'err');
  });
}

var VIEWS = {
  iso:   new T.Vector3(23,17,25),
  top:   new T.Vector3(0.01,39,0.02),
  front: new T.Vector3(0,10,34)
};
var playBtn = document.getElementById('playBtn');
playBtn.addEventListener('click', function(){
  running = !running;
  playBtn.textContent = running ? '暂停' : '继续';
  document.getElementById('statusText').textContent = running ? '运行中' : '已暂停';
  document.getElementById('pulse').classList.toggle('paused', !running);
});
var startBtn = document.getElementById('startBtn');
if(startBtn) startBtn.addEventListener('click', startBtnHandler);
if(completeBtn) completeBtn.addEventListener('click', completeBtnHandler);
if(woSelect) woSelect.addEventListener('change', function(){
  currentWo = pendingWos.filter(function(w){ return w.workorder_id === woSelect.value; })[0] || null;
});
var closeWin = document.getElementById('closeWin');
if(closeWin) closeWin.addEventListener('click', function(){
  if(window.opener) window.close();
  else window.location.href = new URL('index.html', window.location.href).href;
});
var speedInput = document.getElementById('speed');
speedInput.addEventListener('input', function(){
  speedMul = parseFloat(speedInput.value);
  document.getElementById('speedVal').textContent = speedMul.toFixed(1)+'x';
});
document.querySelectorAll('[data-view]').forEach(function(b){
  b.addEventListener('click', function(){
    document.querySelectorAll('[data-view]').forEach(function(x){ x.classList.remove('active'); });
    b.classList.add('active');
    camGoal = VIEWS[b.dataset.view].clone();
  });
});
controls.addEventListener('start', function(){ camGoal = null; });
document.getElementById('resetBtn').addEventListener('click', function(){
  clearProducts();
  spawnTimer = 0; outputCount = 0; finishedIndex = 0;
  finished.forEach(function(f){ world.remove(f); }); finished.length = 0;
  simTime = 0; resetBatch(); linkLog('流水线已复位');
  speedInput.value = 1; speedMul = 1;
  document.getElementById('speedVal').textContent = '1.0x';
  if(!running) playBtn.click();
  camGoal = VIEWS.iso.clone();
  hideInfo();
});

/* ==================== 动画循环 ==================== */
function updateArm(arm, dt){
  var w = simTime*2.2 + arm.phase;
  var base = arm.dir * 1.02;
  arm.shoulder.rotation.x = base + arm.dir * Math.sin(w)*0.17;
  arm.elbow.rotation.x = -arm.dir * (0.42 + Math.cos(w)*0.2);
  arm.yaw.rotation.y = Math.sin(w*0.5)*0.08;
  var grip = 0.09 + (Math.sin(w)>0.55 ? 0.09 : 0);
  arm.clawL.position.x = -grip*1.8;
  arm.clawR.position.x = grip*1.8;
}

function animate(){
  requestAnimationFrame(animate);
  var raw = Math.min(clock.getDelta(), 0.06);
  var dt = raw * (running ? speedMul : 0);

  if(dt > 0){
    simTime += dt;

    rollers.forEach(function(r){ r.rotation.y -= dt*13.5; });
    updateArm(armA, dt);
    updateArm(armB, dt);

    updateFinishedDrop(dt);

    // 并行产线物料动画：沿传送带循环移动 + 核心件轻微起伏
    miniFlows.forEach(function(mf){
      if(!mf.active) return;
      mf.flow.forEach(function(f){
        var x = -11.7 + ((f.offset + simTime * 2.6) % 23.4);
        f.g.position.x = x;
        f.core.position.y = 0.4 + Math.sin(simTime * 2 + f.phase) * 0.04;
        f.core.rotation.y += dt * 1.2;
      });
    });

    feedParts.forEach(function(fp){
      fp.m.rotation.x += dt*0.6; fp.m.rotation.y += dt*0.8;
      fp.m.position.y = 2.4 + Math.sin(simTime*1.7 + fp.phase)*0.28;
    });

    var scanPhase = (simTime*0.85) % 1;
    scanLine.position.y = 3.0 - scanPhase*1.45;
    curtainMat.opacity = 0.12 + Math.sin(simTime*4)*0.05;
    scanLineMat.opacity = 0.65 + Math.sin(simTime*6)*0.3;

    packArm.position.z = 0.8 + Math.max(0, Math.sin(simTime*2.4))*0.62;

    workers.forEach(function(w){
      w.g.position.y = Math.abs(Math.sin(simTime*1.5 + w.phase))*0.035;
      w.g.rotation.y = Math.sin(simTime*0.6 + w.phase)*0.16;
    });

    // 产品生成与流转
    spawnTimer += dt;
    if(spawnTimer >= SPAWN_INTERVAL){
      spawnTimer -= SPAWN_INTERVAL;
      products.push(createProduct());
      fireStation('feed');
    }
    for(var i=products.length-1; i>=0; i--){
      var p = products[i];
      p.x += PRODUCT_SPEED * dt;
      p.g.position.set(p.x, BELT_TOP + 0.02, 0);

      if(!p.coreShown && p.x > -4.5){
        p.coreShown = true; p.core.visible = true;
        fireStation('assembly');
      }
      if(p.coreShown){
        var s = Math.min(1, p.core.scale.x + dt*4.5);
        p.core.scale.setScalar(s);
      }
      if(!p.scanned && p.x > 2.5){
        p.scanned = true;
        scanLineMat.color.setHex(0x8dffb0);
        fireStation('qc');
      }
      if(!p.packed && p.x > 6.2){
        p.packed = true; p.packTime = simTime;
        fireStation('pack');
      }
      if(p.packed && !p.shell.visible && simTime - p.packTime > 0.35){
        p.shell.visible = true;
      }
      if(p.x > 10.4){
        outputCount++;
        fireStation('output');
        addFinished();
        scene.remove(p.g);
        products.splice(i,1);
      }
    }
    if(simTime % 1.2 < dt) scanLineMat.color.setHex(0xa9fff2);

    document.getElementById('mOutput').textContent = outputCount;
    document.getElementById('mWip').textContent = products.length;
    var mins = Math.floor(simTime/60), secs = Math.floor(simTime%60);
    document.getElementById('clock').textContent =
      (mins<10?'0':'')+mins+':'+(secs<10?'0':'')+secs;
  }

  if(camGoal){
    camera.position.lerp(camGoal, Math.min(1, raw*3.2));
    controls.target.lerp(targetGoal, Math.min(1, raw*3.2));
    if(camera.position.distanceTo(camGoal) < 0.08) camGoal = null;
  }

  controls.update();
  renderer.render(scene, camera);
  labelRenderer.render(scene, camera);
}

var clock = new T.Clock();
function onResize(){
  W = sceneEl.clientWidth; H = sceneEl.clientHeight;
  camera.aspect = W/H; camera.updateProjectionMatrix();
  renderer.setSize(W,H); labelRenderer.setSize(W,H);
}
window.addEventListener('resize', onResize);

// 预热几秒的产线状态
for(var k=0;k<3;k++){
  var p0 = createProduct();
  p0.x = -11.3 + k*3.4;
  if(p0.x > -4.5){ p0.coreShown=true; p0.core.visible=true; p0.core.scale.setScalar(1); }
  if(p0.x > 6.2){ p0.packed=true; p0.shell.visible=true; }
  products.push(p0);
}

loadWorkorders();
animate();
setTimeout(function(){ document.getElementById('loading').classList.add('hide'); }, 350);

})();
