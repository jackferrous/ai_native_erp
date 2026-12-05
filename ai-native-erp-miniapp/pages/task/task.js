var api = require('../../utils/api');

var app = getApp();

function positive(value) {
  var n = Number(value);
  return isFinite(n) && n > 0 ? n : 0;
}

Page({
  data: {
    code: '',
    raw: '',
    typeName: '',
    nextAction: '',
    summary: {},
    qty: '1',
    productId: '',
    operationId: '',
    result: 'pass',
    passedQty: '',
    remark: '',
    force: false,
    submitting: false,
    resultMsg: '',
    resultOk: false,
    // 四类单据扫码状态更新
    docStatus: '',
    docQty: '',
    postStock: false
  },

  onLoad: function (query) {
    var code = query.code ? decodeURIComponent(query.code) : '';
    var parsed = null;
    if (query.data) {
      try { parsed = JSON.parse(decodeURIComponent(query.data)); } catch (e) { parsed = null; }
    }
    if (!parsed) {
      wx.showToast({ title: '参数错误，请重新识别', icon: 'none' });
      setTimeout(function () { wx.navigateBack(); }, 800);
      return;
    }
    var p = parsed.parsed || {};
    var summary = parsed.summary || {};
    var totalQty = positive(summary.qty || p.qty);
    var doneQty = positive(summary.passed_qty || summary.inbound_qty || summary.actual_qty);
    var remainingQty = totalQty && doneQty ? Math.max(0, totalQty - doneQty) : (totalQty || doneQty);
    this.setData({
      code: code,
      raw: p.raw || code,
      typeName: p.type_name || p.type || '未知',
      nextAction: parsed.next_action || 'none',
      summary: summary,
      qty: totalQty ? String(totalQty) : '1',
      productId: summary.product_id || p.id || '',
      operationId: p.extra || '',
      passedQty: totalQty ? String(totalQty) : '',
      docStatus: '',
      docQty: remainingQty ? String(remainingQty) : '',
      postStock: false
    });
  },

  onShow: function () {
    if (!app.isLogin()) wx.navigateTo({ url: '/pages/login/login' });
  },

  onQty: function (e) { this.setData({ qty: e.detail.value }); },
  onProductId: function (e) { this.setData({ productId: e.detail.value }); },
  onPassedQty: function (e) { this.setData({ passedQty: e.detail.value }); },
  onRemark: function (e) { this.setData({ remark: e.detail.value }); },
  toggleForce: function () { this.setData({ force: !this.data.force }); },
  togglePostStock: function () { this.setData({ postStock: !this.data.postStock }); },
  setResultPass: function () { this.setData({ result: 'pass' }); },
  setResultFail: function () { this.setData({ result: 'fail' }); },
  onDocStatus: function (e) { this.setData({ docStatus: e.detail.value }); },
  onDocQty: function (e) { this.setData({ docQty: e.detail.value }); },
  setDocStatus: function (e) { this.setData({ docStatus: e.currentTarget.dataset.value }); },

  /** 必填项校验：不通过时提示并停留在当前页。 */
  warn: function (title) {
    wx.showToast({ title: title, icon: 'none' });
    return false;
  },

  submitAction: function (path, body, successMsg) {
    var that = this;
    this.setData({ submitting: true, resultMsg: '' });
    api.post(path, body).then(function () {
      that.setData({ submitting: false, resultOk: true, resultMsg: successMsg });
      wx.showToast({ title: '作业成功', icon: 'success' });
    }).catch(function (err) {
      var msg = err.message || '作业失败';
      that.setData({ submitting: false, resultOk: false, resultMsg: msg });
      wx.showToast({ title: msg, icon: 'none' });
    });
  },

  doPurchaseReceive: function () {
    var qty = parseInt(this.data.qty, 10);
    if (!(qty > 0)) return this.warn('请输入收货数量');
    if (!(this.data.productId || '').trim()) return this.warn('请输入物料ID');
    this.submitAction('/scan/purchase-receive', {
      code: this.data.code,
      qty: qty,
      product_id: this.data.productId,
      force_iqc: this.data.force
    }, '采购收货入库成功');
  },

  doQualityJudge: function () {
    var passedQty = parseInt(this.data.passedQty, 10);
    if (!(passedQty > 0)) return this.warn('请输入合格数量');
    this.submitAction('/scan/quality-judge', {
      code: this.data.code,
      result: this.data.result,
      passed_qty: passedQty,
      remark: this.data.remark
    }, '质量判定提交成功');
  },

  doProductionReport: function () {
    var qty = parseInt(this.data.qty, 10);
    if (!(qty > 0)) return this.warn('请输入报工数量');
    this.submitAction('/scan/production-report', {
      code: this.data.code,
      qty: qty,
      force_ipqc: this.data.force
    }, '报工成功');
  },

  doProductionRelease: function () {
    var that = this;
    this.setData({ submitting: true, resultMsg: '' });
    api.post('/scan/production-release', { code: this.data.code, force: this.data.force }).then(function (data) {
      that.setData({ submitting: false, resultOk: true, resultMsg: '工单已下达（齐套门控通过）' });
      wx.showToast({ title: '下达成功', icon: 'success' });
    }).catch(function (err) {
      var msg = err.message || '下达失败';
      that.setData({ submitting: false, resultOk: false, resultMsg: msg });
      wx.showToast({ title: msg, icon: 'none' });
    });
  },

  doFinishedInbound: function () {
    var that = this;
    this.setData({ submitting: true, resultMsg: '' });
    api.post('/scan/finished-inbound', { code: this.data.code, force_oqc: this.data.force }).then(function (data) {
      that.setData({ submitting: false, resultOk: true, resultMsg: '成品入库成功（OQC 门控通过）' });
      wx.showToast({ title: '入库成功', icon: 'success' });
    }).catch(function (err) {
      var msg = err.message || '入库失败';
      that.setData({ submitting: false, resultOk: false, resultMsg: msg });
      wx.showToast({ title: msg, icon: 'none' });
    });
  },

  /** 四类单据状态更新（质检单/入库单/物流单/物料领用单统一入口）。 */
  doDocumentStatusUpdate: function () {
    if (!this.data.docStatus) return this.warn('请选择目标状态');
    var isLogistics = (this.data.typeName || '').indexOf('物流单') >= 0;
    var docQty = parseInt(this.data.docQty, 10);
    if (!isLogistics && !(docQty > 0)) return this.warn('请输入单据数量');
    var body = {
      code: this.data.code,
      status: this.data.docStatus,
      qty: docQty || 0,
      remark: this.data.remark || ''
    };
    if (this.data.postStock) body.post_stock = true;
    this.submitAction('/scan/document-status', body, '单据状态更新成功');
  },

  goTrace: function () {
    var bizId = this.data.summary && this.data.summary.id ? this.data.summary.id : this.data.raw;
    wx.navigateTo({ url: '/pages/trace/trace?biz_id=' + encodeURIComponent(bizId) });
  }
});
