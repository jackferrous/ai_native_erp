const META = {
  overview:{name:'总览',icon:'◎'},
  copilot:{name:'AI 助理',icon:'✦'},
  hardware:{name:'硬件接入',icon:'⌁'},
  pipeline:{name:'流水线管理',icon:'⛓'},
  analytics:{name:'数据飞轮',icon:'◎'},
  events:{name:'事件流',icon:'⇄'},
};
// 8 大模块各自独立菜单：数据子表、上下游联动、相关领域事件
const MODULE_CONFIG = {
  sales:{
    name:'销售',icon:'◈',
    desc:'客户主数据、报价与销售订单。订单确认后向库存、生产、财务、人事广播事件。',
    tables:[{id:'customers',name:'客户'},{id:'sales_orders',name:'销售订单'}],
    flow:[['销售 → 库存','订单确认 → 库存预留'],['销售 → 生产','订单确认 → 生成工单'],
          ['销售 → 财务','订单确认 → 生成应收'],['销售 → 人事','订单确认 → 业绩计入']],
    prefixes:['sales.','service.'],
  },
  production:{
    name:'生产',icon:'⚙',
    desc:'按订单展开 BOM 生成工单；物料缺口触发采购，完工后触发成品入库。',
    launch:true,
    tables:[{id:'work_orders',name:'生产工单'}],
    flow:[['销售 → 生产','订单确认 → 建工单'],['生产 → 采购','工单创建 → 物料缺口'],
          ['生产 → 库存','工单完工 → 成品入库']],
    prefixes:['production.'],
  },
  inventory:{
    name:'库存',icon:'▤',
    desc:'原料/成品库存台账、安全库存预警与预留；收货与完工触发入库。',
    tables:[{id:'stock',name:'库存台账'}],
    flow:[['销售 → 库存','订单确认 → 预留'],['采购 → 库存','采购收货 → 入库'],
          ['生产 → 库存','工单完工 → 入库'],['库存 → 采购','低库存 → 触发补货']],
    prefixes:['inventory.'],
  },
  procurement:{
    name:'采购',icon:'⇩',
    desc:'依据物料缺口与安全库存生成采购单；收货同时触发库存入库与财务应付。',
    tables:[{id:'purchase_orders',name:'采购单'}],
    flow:[['生产/库存 → 采购','物料缺口 / 低库存'],['采购 → 库存','收货 → 入库'],
          ['采购 → 财务','收货 → 生成应付']],
    prefixes:['procurement.'],
  },
  finance:{
    name:'财务',icon:'¥',
    desc:'应收、应付与回款。回款事件回写销售订单，退货退款走可补偿 Saga。',
    tables:[{id:'ars',name:'应收'},{id:'aps',name:'应付'}],
    flow:[['销售 → 财务','订单确认 → 应收'],['采购 → 财务','采购收货 → 应付'],
          ['财务 → 销售','回款 → 标记已付'],['客服 → 财务','退货 → 退款 Saga']],
    prefixes:['finance.'],
  },
  hr:{
    name:'人事',icon:'♙',
    desc:'员工档案与业绩记录；签单事件自动计入对应销售人员的业绩。',
    tables:[{id:'employees',name:'员工'}],
    flow:[['销售 → 人事','签单 → 业绩计入']],
    prefixes:['hr.'],
  },
  service:{
    name:'客服',icon:'✆',
    desc:'服务工单与退货申请。退货通过 Saga 联动库存、财务、销售，失败时逆序补偿。',
    tables:[{id:'tickets',name:'服务工单'},{id:'returns',name:'退货单'}],
    flow:[['客服 → 库存','退货 → 回补（可补偿）'],['客服 → 财务','退货 → 退款（可补偿）'],
          ['客服 → 销售','退货 → 订单状态回写']],
    prefixes:['service.'],
  },
};
const NAV_GROUPS = [
  {label:'系统',ids:['overview','copilot']},
  {label:'业务模块',ids:Object.keys(MODULE_CONFIG)},
  {label:'AI Native',ids:['hardware','pipeline','analytics']},
  {label:'运维',ids:['events']},
];
const QUICK = ['查看库存','给 C001 下单 300 套 L5','确认','退货','投产 50 套 P001','扫码入库 P001|50|in','传感器监测','查看数据飞轮','新建流水线','回款'];
const TOPO = [
  ['销售','sales.order.confirmed','库存/生产/财务/人事'],
  ['库存','inventory.stock.low','采购'],
  ['生产','production.workorder.created','采购'],
  ['采购','procurement.po.received','库存/财务'],
  ['生产','production.workorder.completed','库存'],
  ['财务','finance.payment.received','销售'],
  ['客服','service.return.requested','库存/财务/销售 (Saga)'],
];
const $ = id => document.getElementById(id);
const activeSub = {};
Object.keys(MODULE_CONFIG).forEach(id => { activeSub[id] = MODULE_CONFIG[id].tables[0].id; });
let currentViewId = 'overview';
function esc(s){ return String(s).replace(/[&<>]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;'}[c])); }
function inline(s){ return esc(s).replace(/\*\*(.+?)\*\*/g,'<strong>$1</strong>'); }
async function get(p){ return (await fetch(p)).json(); }
async function post(p,body){ const r=await fetch(p,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body||{})}); return r.json(); }
function fmtAmount(v){ return typeof v==='number'&&Math.abs(v)>=1000 ? '¥'+(v/100).toLocaleString() : v; }
function renderTable(rows){
  if(!rows||!rows.length) return '<div class="empty">暂无数据</div>';
  const keys=Object.keys(rows[0]);
  return '<div class="table-wrap"><table><thead><tr>'+keys.map(k=>'<th>'+esc(k)+'</th>').join('')+
    '</tr></thead><tbody>'+rows.map(r=>'<tr>'+keys.map(k=>'<td>'+esc(fmtAmount(r[k]))+'</td>').join('')+'</tr>').join('')+
    '</tbody></table></div>';
}
function metaOf(id){ return MODULE_CONFIG[id] || META[id] || {name:id,icon:'·'}; }
function switchView(id){
  if(!$('view-'+id)) return;
  document.querySelectorAll('.view').forEach(v=>v.classList.remove('active'));
  $('view-'+id).classList.add('active');
  document.querySelectorAll('#nav button').forEach(b=>b.classList.toggle('active',b.dataset.id===id));
  currentViewId = id;
  refreshView(id);
}
async function refreshView(id){
  if(id==='overview') await refreshOverview();
  else if(id==='events') await refreshEvents();
  else if(id==='hardware') await refreshHardware();
  else if(id==='pipeline') await refreshPipeline();
  else if(id==='analytics') await refreshAnalytics();
  else if(MODULE_CONFIG[id]) await refreshModule(id);
}

async function refreshHardware(){
  const d=(await get('/api/hardware/devices')).data||[];
  $('hwStats').innerHTML=[['设备总数',d.length],['在线',d.filter(x=>x.status==='online').length],
    ['扫码机',d.filter(x=>x.type==='scanner').length],['传感器',d.filter(x=>x.type==='sensor').length]]
    .map(s=>'<div class="stat"><div class="label">'+s[0]+'</div><div class="value">'+s[1]+'</div></div>').join('');
  $('hwDevices').innerHTML=renderTable(d.map(x=>({设备ID:x.device_id,类型:x.type,协议:x.protocol,
    位置:x.location,状态:x.status,数值:x.current_value!==undefined?x.current_value:'-'})));
  const ev=(await get('/api/hardware/events')).data||[];
  $('hwEvents').innerHTML=renderTable(ev.slice(0,30).map(e=>({事件ID:e.event_id,设备:e.device_id,
    动作:e.action,时间:e.at,数据:e.code||(e.reading&&(e.reading.metric+':'+e.reading.value))||'-'})));
  const sel=$('hwScanDevice');
  if(sel&&!sel.options.length) d.filter(x=>x.type==='scanner').forEach(x=>{
    const o=document.createElement('option');o.value=x.device_id;o.textContent=x.device_id+' '+x.name;sel.appendChild(o);});
}

async function refreshPipeline(){
  const d=(await get('/api/pipelines')).data||[];
  $('plList').innerHTML=renderTable(d.map(p=>({流水线ID:p.pipeline_id,名称:p.name,状态:p.status,
    工位数:(p.stations||[]).length,组件数:(p.components||[]).length,更新:p.updated_at})));
}

async function refreshAnalytics(){
  const r=await get('/api/analytics/overview'); const d=r.data;
  $('fwStats').innerHTML=[['记录总数',d.total_records],['销售额',fmtAmount(d.sales_amount_fen)],
    ['生产量',d.production_qty],['物流量',d.logistics_qty]]
    .map(s=>'<div class="stat"><div class="label">'+s[0]+'</div><div class="value">'+s[1]+'</div></div>').join('');
  $('fwStages').innerHTML=(d.stages||[]).map((s,i)=>'<div class="fw-stage"><div class="fw-no">0'+(i+1)+
    '</div><div class="fw-name">'+esc(s.name)+'</div><div class="fw-desc">'+esc(s.desc)+
    '</div><div class="fw-value">'+s.value+'</div></div>').join('');
  const kinds=d.by_kind||{};
  const max=Math.max(1,...Object.values(kinds));
  $('fwKinds').innerHTML=Object.entries(kinds).map(([k,v])=>'<div class="fw-bar-row"><span class="fw-bar-label">'+
    esc(k)+'</span><div class="fw-bar"><div style="width:'+(v/max*100)+'%"></div></div><span class="fw-bar-val">'+v+'</span></div>').join('')
    ||'<div class="empty">暂无数据，先跑一次剧本</div>';
  const rec=(await get('/api/analytics/records?limit=30')).data||[];
  $('fwRecords').innerHTML=renderTable(rec.map(x=>({类型:x.kind,关联ID:x.ref_id,
    指标:JSON.stringify(x.metrics||{}).slice(0,80),时间:x.recorded_at})));
}
async function refreshOverview(){
  const r=await get('/api/state'); const d=r.data;
  const stats=[['客户',d.customers.length],['销售订单',d.sales_orders.length],
    ['生产工单',d.work_orders.length],['采购单',d.purchase_orders.length],
    ['库存记录',d.stock.length],['应收/应付',d.ars.length+'/'+d.aps.length],
    ['员工',d.employees.length],['领域事件',d.events.length]];
  $('overviewStats').innerHTML=stats.map(s=>'<div class="stat"><div class="label">'+s[0]+'</div><div class="value">'+s[1]+'</div></div>').join('');
  $('topo').innerHTML=TOPO.map(t=>'<div class="topo-row"><span class="mod">'+t[0]+'</span><span class="evt">'+t[1]+
    '</span><span class="arrow">→</span><span class="mod target">'+t[2]+'</span></div>').join('');
  const ev=await get('/api/events');
  $('recentEvents').innerHTML=ev.data.slice(0,12).map(e=>'<div class="event-item"><span class="evtype">'+esc(e.event_type)+
    '</span><span class="evagg">'+esc(e.aggregate_id)+'</span><span class="evtime">'+esc((e.occurred_at||'').slice(11,19))+'</span></div>').join('')||'<div class="empty">暂无事件</div>';
}
async function refreshEvents(){
  const ev=await get('/api/events');
  $('allEvents').innerHTML=renderTable(ev.data.map(e=>({事件ID:e.event_id,类型:e.event_type,聚合:e.aggregate,
    聚合ID:e.aggregate_id,时间:e.occurred_at,请求ID:e.request_id})));
  const sg=await get('/api/sagas');
  $('sagaList').innerHTML=renderTable(sg.data.map(s=>({SagaID:s.saga_id,类型:s.kind,状态:s.status,
    当前步骤:s.current_step,错误:s.error||'-'})));
  const st=await get('/api/state');
  $('deadLetter').innerHTML=renderTable(st.data.dead_letter);
}
async function refreshModule(id){
  const cfg=MODULE_CONFIG[id]; if(!cfg) return;
  const d=(await get('/api/state')).data;
  $('stats-'+id).innerHTML=cfg.tables.map(t=>'<div class="stat"><div class="label">'+esc(t.name)+
    '</div><div class="value">'+((d[t.id]||[]).length)+'</div></div>').join('');
  $('tabs-'+id).innerHTML=cfg.tables.map(t=>'<button data-t="'+t.id+'" class="'+(t.id===activeSub[id]?'active':'')+'">'+
    esc(t.name)+'</button>').join('');
  document.querySelectorAll('#tabs-'+id+' button').forEach(b=>b.onclick=()=>{activeSub[id]=b.dataset.t;refreshModule(id);});
  $('data-'+id).innerHTML=renderTable(d[activeSub[id]]||[]);
  const ev=await get('/api/events');
  const related=(ev.data||[]).filter(e=>cfg.prefixes.some(p=>e.event_type.indexOf(p)===0));
  $('events-'+id).innerHTML=related.slice(0,20).map(e=>'<div class="event-item"><span class="evtype">'+esc(e.event_type)+
    '</span><span class="evagg">'+esc(e.aggregate_id)+'</span><span class="evtime">'+esc((e.occurred_at||'').slice(11,19))+
    '</span></div>').join('')||'<div class="empty">该模块暂无领域事件</div>';
}
function addMsg(role,title,html){
  const box=$('messages'); const div=document.createElement('div');
  div.className='msg '+(role==='user'?'user':'agent');
  div.innerHTML='<div class="avatar">'+(role==='user'?'我':'AI')+'</div><div class="bubble">'+
    '<div class="meta">'+(title?'<span class="badge">'+esc(title)+'</span>':'')+'</div>'+html+'</div>';
  box.appendChild(div); box.scrollTop=box.scrollHeight;
}
function renderResult(r){
  let html='<p>'+inline(r.message||'')+'</p>';
  if(r.request_id) html+='<div class="meta-line">Request: <code>'+esc(r.request_id)+'</code> · Intent: <b>'+esc(r.intent)+'</b></div>';
  // AI Native 执行计划
  if(r.plan&&r.plan.length) html+='<div class="plan-head">执行计划（Plan）</div><div class="plan">'+
    r.plan.map((p,i)=>'<div class="plan-step"><span class="step-no">'+(i+1)+'</span>'+
    '<span class="step-mod">'+esc(p.domain)+'</span><span class="step-act">'+esc(p.desc||p.tool)+
    '</span><span class="step-risk '+(p.status||'pending')+'">'+esc(p.status||'pending')+'</span></div>').join('')+'</div>';
  // 确认门控
  if(r.confirmation_required) html+='<div class="gate">⚠ 高风险动作已生成计划，待确认。回复「确认」或点击下方按钮执行。</div>';
  // 工具执行结果
  if(r.results&&r.results.length) html+='<div class="exec-head">工具调用结果</div><div class="exec">'+
    r.results.map(e=>'<div class="exec-item"><strong>'+esc(e.domain)+' / '+esc(e.tool)+'</strong> · '+
    esc(e.elapsed_ms)+'ms · <span class="'+(e.result&&e.result.error?'fail':'pass')+'">'+
    (e.result&&e.result.error?esc(e.result.error):'done')+'</span></div>').join('')+'</div>';
  // 可观测 trace
  if(r.trace&&r.trace.length) html+='<details class="trace"><summary>决策链路 Trace（'+r.trace.length+' 步·可回放）</summary>'+
    r.trace.map(t=>'<div class="trace-step"><span class="trace-phase">'+esc(t.phase)+'</span>'+
    '<span class="trace-actor">'+esc(t.actor)+'</span><span class="trace-time">'+esc((t.at||'').slice(11,19))+'</span></div>').join('')+'</details>';
  if(r.preview) html+='<div class="preview"><strong>预览：</strong>'+inline(r.preview['动作']||'')+' — '+inline(r.preview['说明']||'')+'</div>';
  if(r.error) html+='<div class="err">'+esc(r.error.message||r.error)+'</div>';
  return html;
}
async function send(text,confirmed=false){
  if(!text) return; $('input').value='';
  addMsg('user','',inline(text));
  const r=confirmed ? await post('/api/copilot/confirm',{message:text,session_id:'web'})
                    : await post('/api/agent/chat',{text:text,session_id:'web'});
  addMsg('agent',r.intent||'AI 助理',renderResult(r));
  window._lastQuery=text;
}
async function runScenario(){
  const btn=$('runBtn'); btn.disabled=true; btn.textContent='运行中…';
  $('checks').innerHTML='正在执行跨模块联动…';
  const r=await post('/api/scenario/run',{});
  $('checkBadge').textContent=r.ok?'全部通过':'存在失败';
  $('checkBadge').style.background=r.ok?'#16a34a':'#dc2626';
  $('checks').innerHTML='<strong>验收结果：'+(r.ok?'全部通过 ✓':'存在失败 ✗')+' · '+r.event_count+' 个领域事件</strong>'+
    '<div class="check-grid">'+Object.entries(r.checks).map(([k,v])=>'<div class="check"><span class="'+(v?'pass':'fail')+'">'+
    (v?'✓':'✗')+'</span><span>'+esc(k)+'</span></div>').join('')+'</div>'+
    '<div class="flow-list">'+r.steps.map(s=>'<div class="flow-step"><span>'+s.step+'</span><span class="fm">'+esc(s.module)+
    '</span><span>'+esc(s.name)+'</span></div>').join('')+'</div>';
  btn.disabled=false; btn.textContent='▶ 一键跑完整联动剧本';
  await refreshOverview();
  if(currentViewId!=='overview') await refreshView(currentViewId);
}
async function runCompensation(){
  const btn=$('compBtn'); btn.disabled=true;
  const r=await post('/api/scenario/compensation',{});
  switchView('events'); await refreshEvents();
  $('checks').innerHTML='<strong>Saga 补偿验证：'+(r.ok?'通过 ✓':'失败 ✗')+'</strong><div class="flow-list">'+
    r.result.saga.steps.map(s=>'<div class="flow-step"><span class="'+(s.status==='ok'?'pass':'fail')+'">'+
    (s.status==='ok'?'✓':'✗')+'</span><span>'+esc(s.step)+'</span><span>'+esc(s.error||'成功')+'</span></div>').join('')+'</div>';
  btn.disabled=false;
}
function buildNav(){
  $('nav').innerHTML=NAV_GROUPS.map(g=>'<span class="nav-label">'+g.label+'</span>'+
    g.ids.map(id=>{const m=metaOf(id);return '<button data-id="'+id+'" class="'+(id==='overview'?'active':'')+'">'+
      m.icon+' '+m.name+'</button>';}).join('')).join('');
  document.querySelectorAll('#nav button').forEach(b=>b.onclick=()=>switchView(b.dataset.id));
}
function buildDomainViews(){
  $('domainViews').innerHTML=Object.keys(MODULE_CONFIG).map(id=>{
    const c=MODULE_CONFIG[id];
    return '<section class="view" id="view-'+id+'">'+
      (c.launch ? '<div class="launch-card"><div class="ic">🏭</div><div class="tx"><b>微缩 3D 工厂流水线</b>'+
        '<span>Three.js 实时渲染 · 工单投产 → 5 道工序 → 完工入库，与生产/库存/事件流真实联动</span></div>'+
        '<div class="launch-actions"><button class="primary" id="launchFactory">3D 工厂 →</button>'+
        '<button id="launchAssets">物料库</button></div></div>' : '')+
      '<div class="panel"><div class="panel-head">'+c.icon+' '+c.name+' <span class="tag">限界上下文</span></div>'+
      '<div class="mod-desc">'+esc(c.desc)+'</div><div class="stats" id="stats-'+id+'"></div>'+
      '<div class="mod-flow">'+c.flow.map(f=>'<div class="topo-row"><span class="mod">'+esc(f[0])+
      '</span><span class="arrow">→</span><span class="evt">'+esc(f[1])+'</span></div>').join('')+'</div></div>'+
      '<div class="panel"><div class="panel-head">模块数据 <span class="tag">'+c.name+' 聚合</span></div>'+
      '<div class="module-tabs" id="tabs-'+id+'"></div><div class="list tall" id="data-'+id+'"></div></div>'+
      '<div class="panel"><div class="panel-head">相关领域事件 <span class="tag">Event Store</span></div>'+
      '<div class="list" id="events-'+id+'"></div></div></section>';
  }).join('');
}
buildDomainViews();
buildNav();
function openStandalone(file,target){
  const url=new URL(file,window.location.href).href;
  const w=window.open(url,target,'width=1500,height=920,left=80,top=60');
  if(!w) window.location.href=url;
}
$('launchFactory').onclick=()=>openStandalone('factory.html','ai-native-factory');
$('launchAssets').onclick=()=>openStandalone('assets.html','ai-native-assets');
$('quick').innerHTML=QUICK.map(q=>'<button>'+esc(q)+'</button>').join('');
document.querySelectorAll('#quick button').forEach((b,i)=>b.onclick=()=>send(QUICK[i]));

// 硬件接入
if($('hwTick')) $('hwTick').onclick=async()=>{await post('/api/hardware/tick',{});await refreshHardware();addMsg('agent','硬件','<p>传感器已采样一次，超限读数已产生告警事件。</p>');};
if($('hwScanBtn')) $('hwScanBtn').onclick=async()=>{const r=await post('/api/hardware/scan',{device_id:$('hwScanDevice').value,code:$('hwScanCode').value||'P001|50|in'});await refreshHardware();addMsg('agent','扫码',renderResult({message:'扫码完成，库存 '+r.data.inventory.before+' → '+r.data.inventory.after,intent:'hardware_scan'}));};
// 流水线管理
if($('plCreate')) $('plCreate').onclick=async()=>{const name=$('plName').value||'自定义流水线';await post('/api/pipelines',{name:name,status:'draft',stations:[],components:[]});$('plName').value='';await refreshPipeline();};
if($('plOpen3d')) $('plOpen3d').onclick=()=>openStandalone('factory.html','ai-native-factory');
$('sendBtn').onclick=()=>{
  const lastBubble=document.querySelector('#messages .msg.agent:last-child .bubble');
  const t=$('input').value;
  if(!t && window._lastQuery && lastBubble && /确认后执行|高风险/.test(lastBubble.innerText||'')){
    send(window._lastQuery,true);
  } else send(t||window._lastQuery);
};
$('input').addEventListener('keydown',e=>{if(e.key==='Enter') $('sendBtn').click();});
$('runBtn').onclick=runScenario;
$('compBtn').onclick=runCompensation;
$('resetBtn').onclick=async()=>{
  await post('/api/reset',{});
  $('messages').innerHTML=''; $('checks').innerHTML='已重置。';
  await refreshOverview();
  if(currentViewId!=='overview') await refreshView(currentViewId);
};
addMsg('agent','AI 协调 Agent','<p>我是企业系统的中枢 Agent，可识别意图、编排跨模块任务、执行确认门控。</p><p>试试：查看库存 / 下单 / 回款 / 退货。高风险动作会先出预览，再次点发送即确认执行。</p>');
refreshOverview();
