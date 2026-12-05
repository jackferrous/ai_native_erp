var api = require('../../utils/api');

var app = getApp();

Page({
  data: {
    bizId: '',
    loading: false,
    searched: false,
    result: false,
    eventCount: 0,
    purchaseStatus: '',
    woStatus: '',
    events: []
  },

  onLoad: function (query) {
    if (query.biz_id) {
      this.setData({ bizId: decodeURIComponent(query.biz_id) }, function () {
        this.doTrace();
      });
    }
  },

  onShow: function () {
    if (!app.isLogin()) wx.navigateTo({ url: '/pages/login/login' });
  },

  onBizId: function (e) { this.setData({ bizId: e.detail.value }); },

  doTrace: function () {
    var that = this;
    var bizId = (this.data.bizId || '').trim();
    if (!bizId) {
      wx.showToast({ title: '请输入业务ID', icon: 'none' });
      return;
    }
    this.setData({ loading: true, searched: true });
    api.get('/scan/trace', { biz_id: bizId }).then(function (data) {
      var status = data.status || {};
      that.setData({
        loading: false,
        result: true,
        eventCount: data.event_count || 0,
        purchaseStatus: status.purchase_status || '—',
        woStatus: status.workorder_status || '—',
        events: data.events || []
      });
    }).catch(function (err) {
      that.setData({ loading: false, result: true, events: [] });
      wx.showToast({ title: err.message || '追溯失败', icon: 'none' });
    });
  }
});
