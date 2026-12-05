var api = require('../../utils/api');

var app = getApp();

Page({
  data: {
    userName: '未登录',
    features: [
      { key: 'scan', icon: '▣', title: '扫码作业', desc: '扫码驱动采购/质检/生产', path: '/pages/scan/scan', tab: true },
      { key: 'trace', icon: '⟳', title: '全流程追溯', desc: '按单号查看扫码作业链', path: '/pages/trace/trace', tab: true },
      { key: 'qrcode', icon: '▤', title: '二维码标签', desc: '生成物料/工单/检验批码', path: '/pages/qrcode/qrcode', tab: false }
    ],
    recent: []
  },

  onShow: function () {
    if (!app.isLogin()) {
      wx.navigateTo({ url: '/pages/login/login' });
      return;
    }
    var user = app.globalData.user || wx.getStorageSync('erp_user') || {};
    this.setData({ userName: user.real_name || user.username || '用户' });
    this.loadRecent();
  },

  loadRecent: function () {
    var that = this;
    api.get('/scan/log', { limit: 5 }).then(function (data) {
      that.setData({ recent: data.items || [] });
    }).catch(function () {
      that.setData({ recent: [] });
    });
  },

  goScan: function () { wx.switchTab({ url: '/pages/scan/scan' }); },

  onFeature: function (e) {
    var path = e.currentTarget.dataset.path;
    var isTab = false;
    for (var i = 0; i < this.data.features.length; i++) {
      if (this.data.features[i].path === path) { isTab = this.data.features[i].tab; break; }
    }
    if (isTab) wx.switchTab({ url: path });
    else wx.navigateTo({ url: path });
  }
});
