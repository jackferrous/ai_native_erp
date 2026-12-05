var api = require('../../utils/api');

Page({
  data: {
    types: ['PO', 'IQC', 'IPQC', 'FAI', 'OQC', 'WO', 'ITEM', 'LOC', 'SO', 'INS', 'INB', 'LOG', 'MISS'],
    typeLabels: ['采购订单(PO)', '来料检验(IQC)', '过程检验(IPQC)', '首件检验(FAI)', '成品检验(OQC)', '生产工单(WO)', '物料(ITEM)', '库位(LOC)', '销售订单(SO)', '质检单(INS)', '入库单(INB)', '物流单(LOG)', '物料领用单(MISS)'],
    typeIndex: 0,
    bizId: '',
    extra: '',
    showExtra: false,
    loading: false,
    qrImage: '',
    qrText: '',
    qrUrl: ''
  },

  onTypeChange: function (e) {
    var idx = parseInt(e.detail.value, 10) || 0;
    this.setData({ typeIndex: idx, showExtra: this.data.types[idx] === 'WO' });
  },

  onBizId: function (e) { this.setData({ bizId: e.detail.value }); },
  onExtra: function (e) { this.setData({ extra: e.detail.value }); },

  generate: function () {
    var that = this;
    var bizId = (this.data.bizId || '').trim();
    var type = this.data.types[this.data.typeIndex];
    if (!bizId) {
      wx.showToast({ title: '请输入业务ID', icon: 'none' });
      return;
    }
    this.setData({ loading: true });
    api.get('/scan/qrcode', {
      type: type,
      id: bizId,
      extra: this.data.extra || '',
      mode: 'url'
    }).then(function (data) {
      that.setData({ loading: false, qrImage: data.image, qrText: data.text, qrUrl: data.url || '' });
      wx.showToast({ title: '二维码生成成功', icon: 'success' });
    }).catch(function (err) {
      that.setData({ loading: false });
      wx.showToast({ title: err.message || '生成失败', icon: 'none' });
    });
  }
});
