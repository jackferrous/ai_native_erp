/* ============================================================
 * FactoryAssets — 工厂常用物料 3D 资产库
 * 用法：在引入 THREE 之后引入本文件，然后
 *   var model = FactoryAssets.create('plastic-crate', THREE);
 *   scene.add(model);
 * 所有模型：原点位于底部中心，y=0 为落地基准面，可直接摆放。
 * ============================================================ */
(function (global) {
'use strict';

var CATEGORIES = [
  { id: 'logistics', name: '物流容器', en: 'LOGISTICS', color: '#159c96' },
  { id: 'workstation', name: '工位装备', en: 'WORKSTATION', color: '#e58b2b' },
  { id: 'safety', name: '安全设施', en: 'SAFETY', color: '#e0b423' },
  { id: 'utility', name: '公用动力', en: 'UTILITY', color: '#5b8dc4' },
  { id: 'packaging', name: '包装辅料', en: 'PACKAGING', color: '#a9845d' }
];

var CATALOG = [
  { id:'euro-pallet', name:'欧式托盘', en:'EURO PALLET', cat:'logistics', size:'1200 × 800 × 144 mm', desc:'标准欧标木托盘，九脚结构，适用于叉车与货架存储，是车间物料搬运的基础单元。' },
  { id:'wood-pallet', name:'木质托盘', en:'WOODEN PALLET', cat:'logistics', size:'1200 × 1000 × 150 mm', desc:'重型实木托盘，承重高，用于成品码垛与长途运输，可多层堆叠。' },
  { id:'plastic-crate', name:'塑料周转箱', en:'PLASTIC CRATE', cat:'logistics', size:'600 × 400 × 280 mm', desc:'可堆式注塑周转箱，带加强筋与把手，适用于零件周转与线边供料。' },
  { id:'fold-bin', name:'折叠料箱', en:'FOLDABLE BIN', cat:'logistics', size:'800 × 600 × 580 mm', desc:'空箱可折叠回收，显著降低返程物流体积，常用于循环取料。' },
  { id:'ibc-tote', name:'IBC 吨桶', en:'IBC TOTE', cat:'logistics', size:'1200 × 1000 × 1160 mm', desc:'金属外框 + 聚乙烯内胆的液体包装容器，底部带阀门，配托盘使用。' },
  { id:'steel-rack', name:'仓储料架', en:'STORAGE RACK', cat:'logistics', size:'1800 × 900 × 1800 mm', desc:'轻型组合式料架，三层存储，适合线边库与备件区定量存放。' },

  { id:'workbench', name:'装配工作台', en:'ASSEMBLY BENCH', cat:'workstation', size:'1800 × 750 × 850 mm', desc:'带下层置物板、抽屉与挂板的装配工位台，台面防静电，可安装工装夹具。' },
  { id:'tool-cabinet', name:'移动工具柜', en:'TOOL CABINET', cat:'workstation', size:'700 × 460 × 1000 mm', desc:'多抽屉工具柜，带脚轮与中央锁，用于工位器具定置管理。' },
  { id:'light-shelf', name:'轻型货架', en:'LIGHT SHELF', cat:'workstation', size:'1500 × 500 × 1800 mm', desc:'四层轻型货架，存放小件物料与包装耗材，层高可调。' },
  { id:'roller-conveyor', name:'滚筒输送段', en:'ROLLER CONVEYOR', cat:'workstation', size:'3000 × 700 × 850 mm', desc:'无动力滚筒输送线标准段，机架为型材，滚筒间距 75 mm，可自由拼接。' },
  { id:'robot-arm', name:'六轴机械臂', en:'6-AXIS ROBOT', cat:'workstation', size:'工作半径 1600 mm', desc:'通用六轴工业机器人，末端可换夹爪/吸盘，用于上下料、装配与码垛。' },
  { id:'inspection-bench', name:'视觉质检台', en:'INSPECTION BENCH', cat:'workstation', size:'1200 × 700 × 1500 mm', desc:'带相机支架、环形光源与显示器的离线抽检工位，用于缺陷复核。' },

  { id:'safety-fence', name:'安全围栏', en:'SAFETY FENCE', cat:'safety', size:'2000 × 1800 mm（每片）', desc:'机器人隔离围栏，金属网片 + 黄色立柱，带安全门锁，防止人员误入。' },
  { id:'warning-bollard', name:'防撞警示柱', en:'WARNING BOLLARD', cat:'safety', size:'Φ 150 × 1000 mm', desc:'黄黑反光警示柱，用于通道分隔与设备防撞，可加链条连接。' },
  { id:'fire-extinguisher', name:'灭火器', en:'FIRE EXTINGUISHER', cat:'safety', size:'Φ 130 × 550 mm', desc:'手提式干粉灭火器，配挂钩，按消防要求定置摆放并定期检查。' },
  { id:'floor-sign', name:'地面标识牌', en:'FLOOR SIGN', cat:'safety', size:'600 × 400 mm', desc:'地面安全标线牌，用于标注安全通道、堆放区与危险区域。' },
  { id:'guard-rail', name:'防撞护栏', en:'GUARD RAIL', cat:'safety', size:'2400 × 800 mm', desc:'黄色防撞护栏，保护设备与墙角免受叉车碰撞，常见于通道转角。' },

  { id:'power-cabinet', name:'配电柜', en:'POWER CABINET', cat:'utility', size:'800 × 400 × 2000 mm', desc:'车间动力配电柜，带指示灯、急停与通风百叶，需预留检修空间。' },
  { id:'air-unit', name:'气源处理单元', en:'AIR SERVICE UNIT', cat:'utility', size:'600 × 300 × 900 mm', desc:'过滤、调压、润滑三联件，为气动设备提供稳定洁净的压缩空气。' },
  { id:'pipe-rack', name:'管道支架', en:'PIPE RACK', cat:'utility', size:'2400 × 500 × 2200 mm', desc:'车间公用工程管道支架，可承载气管、水管与电缆桥架。' },

  { id:'carton', name:'瓦楞纸箱', en:'CORRUGATED CARTON', cat:'packaging', size:'400 × 300 × 300 mm', desc:'标准五层瓦楞纸箱，封箱胶带 + 标签，用于成品出货包装。' },
  { id:'label-printer', name:'标签打印机', en:'LABEL PRINTER', cat:'packaging', size:'280 × 220 × 180 mm', desc:'热敏/热转印条码打印机，现场打印物料标签与序列号。' },
  { id:'parts-bin', name:'零件盒', en:'PARTS BIN', cat:'packaging', size:'230 × 150 × 120 mm', desc:'可堆叠斜口零件盒，配标签卡槽，用于小件分类与拣选。' }
];

/* ---------- 通用建模助手 ---------- */
function makeHelpers(T) {
  function material(color, opts) {
    var o = { color: color, roughness: 0.72, metalness: 0.05 };
    if (opts) for (var k in opts) o[k] = opts[k];
    return new T.MeshStandardMaterial(o);
  }
  function add(parent, geo, color, x, y, z, opts) {
    var m = new T.Mesh(geo, material(color, opts));
    m.position.set(x, y, z);
    m.castShadow = true; m.receiveShadow = true;
    parent.add(m);
    return m;
  }
  return {
    group: function () { return new T.Group(); },
    box: function (p, w,h,d, c, x,y,z, o) { return add(p, new T.BoxGeometry(w,h,d), c, x,y,z, o); },
    cyl: function (p, rt,rb,h, c, x,y,z, s, o) { return add(p, new T.CylinderGeometry(rt,rb,h,s||16), c, x,y,z, o); },
    sph: function (p, r, c, x,y,z, o) { return add(p, new T.SphereGeometry(r,16,12), c, x,y,z, o); },
    plane: function (p, w,h, c, x,y,z, o) {
      var m = add(p, new T.PlaneGeometry(w,h), c, x,y,z, o);
      m.material.side = T.DoubleSide;
      return m;
    }
  };
}

/* ---------- 各物料构建函数 ---------- */
var BUILDERS = {

'euro-pallet': function (H) {
  var g = H.group(), w = H.box, wood = 0xc9a274, dark = 0xb08a5e;
  [-0.62, 0, 0.62].forEach(function (z) { w(g, 2.4,0.09,0.16, dark, 0,0.05,z); });
  [-0.95,0,0.95].forEach(function (x) {
    [-0.62,0,0.62].forEach(function (z) { w(g, 0.2,0.12,0.2, dark, x,0.14,z); });
  });
  for (var i=-3;i<=3;i++) w(g, 2.4,0.07,0.19, wood, 0,0.24,i*0.21);
  return g;
},

'wood-pallet': function (H) {
  var g = H.group(), w = H.box, wood = 0xbb8d5c, dark = 0x9c7249;
  [-0.7,0,0.7].forEach(function (z) { w(g, 2.4,0.12,0.18, dark, 0,0.06,z); });
  for (var i=-4;i<=4;i++) w(g, 2.4,0.08,0.16, wood, 0,0.16,i*0.2);
  for (var j=-4;j<=4;j++) w(g, 2.4,0.08,0.16, wood, 0,0.27,j*0.2);
  w(g, 2.35,0.06,0.1, dark, 0,0.33,-0.82);
  w(g, 2.35,0.06,0.1, dark, 0,0.33,0.82);
  return g;
},

'plastic-crate': function (H) {
  var g = H.group(), w = H.box, c = 0x2f83c4, d = 0x236ca3;
  w(g, 0.9,0.05,0.6, d, 0,0.03,0);
  w(g, 0.9,0.5,0.045, c, 0,0.28,-0.29);
  w(g, 0.9,0.5,0.045, c, 0,0.28,0.29);
  w(g, 0.045,0.5,0.6, c, -0.44,0.28,0);
  w(g, 0.045,0.5,0.6, c, 0.44,0.28,0);
  w(g, 0.96,0.06,0.66, d, 0,0.55,0);
  [-0.24,0,0.24].forEach(function (x) {
    w(g, 0.035,0.42,0.06, d, x,0.28,-0.315);
    w(g, 0.035,0.42,0.06, d, x,0.28,0.315);
  });
  w(g, 0.34,0.1,0.02, 0x1b4f75, -0.28,0.26,-0.32);
  w(g, 0.34,0.1,0.02, 0x1b4f75, 0.28,0.26,0.32);
  return g;
},

'fold-bin': function (H) {
  var g = H.group(), w = H.box, c = 0x6c7f8c, d = 0x4e606c;
  w(g, 1.2,0.08,0.9, d, 0,0.04,0);
  w(g, 1.2,0.62,0.05, c, 0,0.35,-0.44);
  w(g, 1.2,0.62,0.05, c, 0,0.35,0.44);
  w(g, 0.05,0.62,0.9, c, -0.59,0.35,0);
  w(g, 0.05,0.62,0.9, c, 0.59,0.35,0);
  w(g, 1.24,0.07,0.94, d, 0,0.68,0);
  [[-0.6,-0.45],[0.6,-0.45],[-0.6,0.45],[0.6,0.45]].forEach(function (p) {
    w(g, 0.08,0.7,0.08, 0x35454f, p[0],0.36,p[1]);
  });
  w(g, 0.55,0.14,0.02, 0xe8b93f, 0,0.4,0.47);
  return g;
},

'ibc-tote': function (H) {
  var g = H.group(), w = H.box, c = H.cyl;
  w(g, 1.2,0.14,1.0, 0xb98d5d, 0,0.07,0);
  c(g, 0.44,0.44,0.95, 0xf0f2f0, 0,0.62,0, 20, {roughness:0.35});
  c(g, 0.46,0.46,0.06, 0xd6dad8, 0,1.12,0, 20);
  c(g, 0.08,0.08,0.12, 0x5f6f7a, 0,1.18,0, 12);
  [[-0.48,-0.42],[0.48,-0.42],[-0.48,0.42],[0.48,0.42]].forEach(function (p) {
    w(g, 0.045,1.2,0.045, 0xa9b6c0, p[0],0.66,p[1], {metalness:0.6});
  });
  [-0.62,0,0.62].forEach(function (y) {
    w(g, 1.02,0.035,0.035, 0xa9b6c0, 0,y,-0.44, {metalness:0.6});
    w(g, 1.02,0.035,0.035, 0xa9b6c0, 0,y,0.44, {metalness:0.6});
    w(g, 0.035,0.035,0.92, 0xa9b6c0, -0.5,y,0, {metalness:0.6});
    w(g, 0.035,0.035,0.92, 0xa9b6c0, 0.5,y,0, {metalness:0.6});
  });
  w(g, 0.22,0.16,0.18, 0x4c5b66, 0.36,0.22,0.5);
  return g;
},

'steel-rack': function (H) {
  var g = H.group(), w = H.box;
  [[-0.85,-0.42],[0.85,-0.42],[-0.85,0.42],[0.85,0.42]].forEach(function (p) {
    w(g, 0.07,1.8,0.07, 0x3b7fc0, p[0],0.9,p[1], {metalness:0.4});
  });
  [0.15,0.72,1.3,1.78].forEach(function (y) {
    w(g, 1.76,0.06,0.88, 0xe0a23c, 0,y,0);
    w(g, 1.76,0.08,0.05, 0x3b7fc0, 0,y,-0.44);
    w(g, 1.76,0.08,0.05, 0x3b7fc0, 0,y,0.44);
  });
  w(g, 0.5,0.34,0.42, 0xc9a274, -0.45,0.4,0);
  w(g, 0.44,0.3,0.4, 0xbf924f, 0.35,0.4,0.06);
  w(g, 0.6,0.26,0.36, 0x2f83c4, 0,0.98,0);
  return g;
},

'workbench': function (H) {
  var g = H.group(), w = H.box;
  w(g, 1.8,0.09,0.75, 0xd9d2bd, 0,0.86,0, {roughness:0.6});
  w(g, 1.84,0.04,0.79, 0x6f7d88, 0,0.8,0, {metalness:0.4});
  [[-0.82,-0.32],[0.82,-0.32],[-0.82,0.32],[0.82,0.32]].forEach(function (p) {
    w(g, 0.09,0.8,0.09, 0x7f8d98, p[0],0.4,p[1]);
  });
  w(g, 1.7,0.05,0.68, 0x9aa7b2, 0,0.28,0);
  w(g, 0.5,0.42,0.6, 0x3f8f8a, -0.6,0.55,0);
  [-0.15,0.15].forEach(function (y) { w(g, 0.4,0.02,0.02, 0xcfd8de, -0.6,0.55+y,0.31); });
  w(g, 1.0,0.7,0.04, 0xbac6ce, 0.4,1.2,-0.36);
  for (var i=0;i<6;i++) w(g, 0.7,0.025,0.02, 0x8795a0, 0.4,1.0+i*0.08,-0.38);
  w(g, 0.26,0.12,0.26, 0x4a5a66, 0.55,0.96,0.05, {metalness:0.5});
  return g;
},

'tool-cabinet': function (H) {
  var g = H.group(), w = H.box;
  w(g, 0.7,0.92,0.46, 0xc4483f, 0,0.53,0);
  w(g, 0.72,0.05,0.48, 0x9c352d, 0,1.01,0);
  for (var i=0;i<4;i++) {
    w(g, 0.64,0.18,0.02, 0xd45a4e, 0,0.24+i*0.22,0.24);
    w(g, 0.26,0.025,0.03, 0xe8e1d4, 0,0.24+i*0.22,0.26);
  }
  [[-0.28,-0.18],[0.28,-0.18],[-0.28,0.18],[0.28,0.18]].forEach(function (p) {
    H.cyl(g, 0.07,0.07,0.05, 0x2b3238, p[0],0.08,p[1], 12);
  });
  return g;
},

'light-shelf': function (H) {
  var g = H.group(), w = H.box;
  [[-0.72,-0.23],[0.72,-0.23],[-0.72,0.23],[0.72,0.23]].forEach(function (p) {
    w(g, 0.05,1.8,0.05, 0x6f7d88, p[0],0.9,p[1]);
  });
  [0.1,0.55,1.0,1.45,1.78].forEach(function (y) {
    w(g, 1.5,0.045,0.5, 0xbec9d1, 0,y,0);
  });
  [0.32,0.78,1.24].forEach(function (y, i) {
    w(g, 0.36,0.28,0.3, i===1?0x2f83c4:0xc9a274, -0.4,y+0.16,0);
    w(g, 0.3,0.24,0.28, 0xd7b98a, 0.35,y+0.14,0);
  });
  return g;
},

'roller-conveyor': function (H) {
  var g = H.group(), w = H.box, c = H.cyl;
  [-0.38,0.38].forEach(function (z) {
    w(g, 3.0,0.18,0.09, 0x7f8d98, 0,0.78,z, {metalness:0.45});
    w(g, 3.0,0.05,0.11, 0x2f9c99, 0,0.9,z);
  });
  for (var x=-1.35;x<=1.35;x+=0.15) {
    var rg = H.group(); rg.position.set(x,0.72,0); rg.rotation.x = Math.PI/2; g.add(rg);
    c(rg, 0.075,0.075,0.68, 0xc8d3da, 0,0,0, 12, {metalness:0.6,roughness:0.32});
  }
  [-1.25,0,1.25].forEach(function (x) {
    w(g, 0.08,0.7,0.08, 0x9aa7b2, x,0.35,-0.34);
    w(g, 0.08,0.7,0.08, 0x9aa7b2, x,0.35,0.34);
    w(g, 0.5,0.06,0.8, 0x8795a0, x,0.04,0);
  });
  return g;
},

'robot-arm': function (H) {
  var g = H.group(), w = H.box, c = H.cyl;
  c(g, 0.38,0.44,0.18, 0x5f6d78, 0,0.09,0);
  c(g, 0.29,0.33,0.62, 0xe98e36, 0,0.48,0);
  c(g, 0.3,0.3,0.18, 0x46525d, 0,0.85,0);
  var shoulder = H.group(); shoulder.position.y = 0.88; g.add(shoulder);
  w(shoulder, 0.24,0.85,0.28, 0xe98e36, 0,0.42,0);
  c(shoulder, 0.16,0.16,0.32, 0x3d4853, 0,0,0, 14).rotation.z = Math.PI/2;
  shoulder.rotation.x = 0.55;
  var elbow = H.group(); elbow.position.y = 0.85; shoulder.add(elbow);
  c(elbow, 0.13,0.13,0.28, 0x3d4853, 0,0,0, 12).rotation.z = Math.PI/2;
  w(elbow, 0.18,0.7,0.22, 0xe98e36, 0,0.35,0);
  elbow.rotation.x = -0.9;
  var wrist = H.group(); wrist.position.y = 0.7; elbow.add(wrist);
  c(wrist, 0.12,0.12,0.16, 0x46525d, 0,0,0, 12);
  w(wrist, 0.28,0.12,0.28, 0x9aa7b2, 0,0.12,0);
  w(wrist, 0.07,0.24,0.1, 0xd8e0e6, -0.15,-0.06,0);
  w(wrist, 0.07,0.24,0.1, 0xd8e0e6, 0.15,-0.06,0);
  return g;
},

'inspection-bench': function (H) {
  var g = H.group(), w = H.box;
  w(g, 1.2,0.08,0.7, 0xd9d2bd, 0,0.82,0);
  [[-0.54,-0.3],[0.54,-0.3],[-0.54,0.3],[0.54,0.3]].forEach(function (p) {
    w(g, 0.07,0.8,0.07, 0x7f8d98, p[0],0.4,p[1]);
  });
  w(g, 0.08,1.4,0.08, 0x7f8d98, -0.45,1.55,-0.25);
  w(g, 0.08,1.4,0.08, 0x7f8d98, 0.45,1.55,-0.25);
  w(g, 1.0,0.08,0.08, 0x7f8d98, 0,2.22,-0.25);
  H.sph(g, 0.11, 0x2b3238, 0,2.12,-0.25);
  H.cyl(g, 0.16,0.16,0.06, 0x8fd8e0, 0,1.95,-0.25, 16, {emissive:0x4fb8c4,emissiveIntensity:0.5});
  w(g, 0.5,0.34,0.04, 0x263b40, 0.28,1.32,-0.28);
  w(g, 0.44,0.28,0.01, 0x7fe3c8, 0.28,1.32,-0.255);
  w(g, 0.3,0.18,0.22, 0x3f8f8a, -0.3,0.96,0);
  return g;
},

'safety-fence': function (H) {
  var g = H.group(), w = H.box;
  [-1.0,1.0].forEach(function (x) {
    w(g, 0.08,1.8,0.08, 0xe8b93f, x,0.9,0);
    w(g, 0.22,0.06,0.22, 0x9aa7b2, x,0.03,0);
  });
  w(g, 2.0,0.05,0.05, 0xe8b93f, 0,1.78,0);
  w(g, 2.0,0.05,0.05, 0xe8b93f, 0,0.12,0);
  for (var x=-0.92;x<=0.92;x+=0.14) w(g, 0.012,1.6,0.012, 0xc7d2d8, x,0.95,0);
  for (var y=0.2;y<=1.65;y+=0.14) w(g, 1.86,0.012,0.012, 0xc7d2d8, 0,y,0);
  w(g, 0.34,0.22,0.02, 0xf5f1e6, 0,1.0,0.03);
  w(g, 0.2,0.05,0.025, 0xd4473f, 0,1.02,0.05);
  return g;
},

'warning-bollard': function (H) {
  var g = H.group(), c = H.cyl, w = H.box;
  c(g, 0.19,0.22,0.09, 0x4a5660, 0,0.045,0, 18);
  for (var i=0;i<6;i++) c(g, 0.09,0.09,0.15, i%2?0x2b3238:0xf2c94c, 0,0.15+i*0.15,0, 14);
  c(g, 0.1,0.1,0.05, 0xf2c94c, 0,1.06,0, 14);
  w(g, 0.16,0.08,0.02, 0xf5f1e6, 0,0.72,0.095);
  return g;
},

'fire-extinguisher': function (H) {
  var g = H.group(), c = H.cyl, w = H.box;
  c(g, 0.13,0.14,0.5, 0xd23c32, 0,0.35,0, 18);
  c(g, 0.055,0.055,0.11, 0x2b3238, 0,0.65,0, 12);
  w(g, 0.19,0.06,0.09, 0x3b454d, 0,0.73,0);
  w(g, 0.22,0.025,0.035, 0x6f7d88, 0.02,0.79,0);
  c(g, 0.012,0.012,0.32, 0x2b3238, 0.11,0.52,0.02, 8).rotation.z = -0.35;
  w(g, 0.16,0.13,0.01, 0xf5f1e6, 0,0.36,0.135);
  w(g, 0.11,0.02,0.012, 0xd23c32, 0,0.38,0.145);
  return g;
},

'floor-sign': function (H) {
  var g = H.group(), w = H.box;
  w(g, 0.6,0.012,0.4, 0xf2c94c, 0,0.01,0);
  w(g, 0.56,0.014,0.36, 0x2b3238, 0,0.018,0);
  w(g, 0.52,0.016,0.32, 0xf2c94c, 0,0.024,0);
  for (var i=-2;i<=2;i++) {
    var b = w(g, 0.06,0.002,0.24, 0x2b3238, i*0.09,0.034,0);
    b.rotation.y = -0.5;
  }
  return g;
},

'guard-rail': function (H) {
  var g = H.group(), w = H.box, c = H.cyl;
  [-1.1,0,1.1].forEach(function (x) {
    w(g, 0.1,0.78,0.1, 0xe8b93f, x,0.39,0);
    w(g, 0.24,0.06,0.24, 0x5f6d78, x,0.03,0);
  });
  [0.32,0.7].forEach(function (y) {
    w(g, 2.3,0.09,0.09, 0xe8b93f, 0,y,0);
    for (var i=-1;i<=1;i++) w(g, 0.16,0.095,0.095, 0x2b3238, i*1.1,y,0);
  });
  return g;
},

'power-cabinet': function (H) {
  var g = H.group(), w = H.box, c = H.cyl;
  w(g, 0.8,2.0,0.4, 0xbac5cd, 0,1.0,0, {metalness:0.25});
  w(g, 0.76,1.94,0.02, 0xa8b5be, 0,1.0,0.21);
  w(g, 0.02,1.9,0.03, 0x8795a0, 0,1.0,0.23);
  for (var i=0;i<8;i++) w(g, 0.5,0.02,0.012, 0x7f8d98, 0,0.35+i*0.035,0.225);
  [0,1].forEach(function (i) {
    c(g, 0.035,0.035,0.02, i?0xe05252:0x4caf50, 0.26-i*0.11,1.62,0.24, 12,
      {emissive:i?0x8a2020:0x1e6b28, emissiveIntensity:0.5});
  });
  c(g, 0.08,0.08,0.05, 0xd23c32, -0.26,1.35,0.25, 16);
  w(g, 0.22,0.12,0.03, 0x4a5660, 0.22,1.35,0.24);
  w(g, 0.9,0.08,0.5, 0x7f8d98, 0,0.04,0);
  return g;
},

'air-unit': function (H) {
  var g = H.group(), w = H.box, c = H.cyl;
  w(g, 0.6,0.06,0.3, 0x8795a0, 0,0.9,0);
  [-0.22,0,0.22].forEach(function (x, i) {
    c(g, 0.09,0.09,0.34, [0x8fa0ac,0x4a90c9,0xe0a23c][i], x,1.12,0, 16);
    c(g, 0.1,0.1,0.04, 0x5f6d78, x,0.96,0, 16);
    c(g, 0.1,0.1,0.04, 0x5f6d78, x,1.3,0, 16);
  });
  [-0.22,0.22].forEach(function (x) {
    w(g, 0.06,0.03,0.02, 0xf5f1e6, x,1.16,0.1);
    c(g, 0.055,0.055,0.02, 0xf5f1e6, x,1.16,0.12, 16);
  });
  [[-0.25,-0.11],[0.25,-0.11],[-0.25,0.11],[0.25,0.11]].forEach(function (p) {
    w(g, 0.05,0.9,0.05, 0x9aa7b2, p[0],0.45,p[1]);
  });
  return g;
},

'pipe-rack': function (H) {
  var g = H.group(), w = H.box, c = H.cyl;
  [[-1.1,-0.2],[1.1,-0.2],[-1.1,0.2],[1.1,0.2]].forEach(function (p) {
    w(g, 0.08,2.2,0.08, 0x8795a0, p[0],1.1,p[1]);
  });
  w(g, 2.3,0.08,0.55, 0x9aa7b2, 0,1.7,0);
  w(g, 2.3,0.08,0.55, 0x9aa7b2, 0,2.15,0);
  [0,1].forEach(function (i) {
    var y = 1.82 + i*0.45;
    var p = c(g, 0.075,0.075,2.3, i?0x4a90c9:0xc7a15c, 0,y,0, 14, {metalness:0.4});
    p.rotation.z = Math.PI/2;
    [-0.7,0.7].forEach(function (x) {
      c(g, 0.1,0.1,0.08, 0x5f6d78, x,y,0, 14).rotation.z = Math.PI/2;
    });
  });
  w(g, 0.35,0.22,0.3, 0x6f7d88, 0.6,0.12,0);
  return g;
},

'carton': function (H) {
  var g = H.group(), w = H.box;
  w(g, 0.4,0.3,0.3, 0xc9a274, 0,0.15,0, {roughness:0.95});
  w(g, 0.42,0.035,0.06, 0xe8dfc9, 0,0.31,0, {roughness:0.9});
  w(g, 0.18,0.12,0.01, 0xf2efe4, -0.08,0.17,0.155);
  w(g, 0.12,0.015,0.012, 0x5f6d78, -0.08,0.2,0.163);
  w(g, 0.1,0.015,0.012, 0x5f6d78, -0.09,0.16,0.163);
  return g;
},

'label-printer': function (H) {
  var g = H.group(), w = H.box, c = H.cyl;
  w(g, 0.28,0.14,0.22, 0x4a5660, 0,0.07,0);
  w(g, 0.28,0.09,0.22, 0x6f7d88, 0,0.18,0);
  w(g, 0.22,0.02,0.03, 0x2b3238, 0,0.15,0.115);
  w(g, 0.16,0.05,0.01, 0x7fe3c8, 0,0.21,0.113);
  c(g, 0.06,0.06,0.2, 0xf2efe4, 0,0.27,-0.04, 16).rotation.z = Math.PI/2;
  w(g, 0.15,0.005,0.12, 0xf2efe4, 0,0.24,0.15);
  return g;
},

'parts-bin': function (H) {
  var g = H.group(), w = H.box;
  var colors = [0xe8b93f, 0x2f83c4, 0x4caf50];
  for (var i=0;i<3;i++) {
    var x = (i-1)*0.26, c = colors[i];
    w(g, 0.23,0.11,0.16, c, x,0.055,0);
    w(g, 0.23,0.02,0.16, c, x,0.12,0);
    w(g, 0.23,0.1,0.02, c, x,0.16,-0.08);
    w(g, 0.1,0.055,0.005, 0xf2efe4, x,0.08,0.083);
  }
  return g;
}
};

/* ---------- 对外接口 ---------- */
function create(id, T) {
  if (!T || !T.Group) throw new Error('FactoryAssets.create 需要传入 THREE 对象');
  var H = makeHelpers(T);
  var build = BUILDERS[id];
  if (!build) throw new Error('未知物料: ' + id);
  var model = build(H);
  model.userData.assetId = id;
  return model;
}

function get(id) {
  for (var i=0;i<CATALOG.length;i++) if (CATALOG[i].id === id) return CATALOG[i];
  return null;
}

global.FactoryAssets = {
  catalog: CATALOG,
  categories: CATEGORIES,
  create: create,
  get: get,
  version: '1.0.0'
};

})(window);
