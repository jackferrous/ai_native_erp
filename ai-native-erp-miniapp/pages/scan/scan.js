var api = require('../../utils/api');

var app = getApp();

Page({
  data: {
    manualCode: '',
    steps: [
      '采购单码 → IQC 门控 → 收货入库',
      '检验批码 → 合格判定 → 放行',
      '工单码(含工序) → IPQC 门控 → 报工',
      '工单码 → 齐套门控 → 下达',
      '工单码 → OQC 门控 → 成品入库'
    ]
  },

  onShow: function () {
    if (!app.isLogin()) {
      wx.navigateTo({ url: '/pages/login/login' });
    }
  },

  onManualCode: function (e) { this.setData({ manualCode: e.detail.value }); },

  handleScan: function () {
    var that = this;
    wx.scanCode({
      onlyFromCamera: false,
      scanType: ['qrCode', 'barCode'],
      success: function (res) {
        that.resolveCode(res.result);
      },
      fail: function (err) {
        var msg = err && err.errMsg || '';
        // 用户主动取消不打扰；权限/设备异常要给出提示，避免误以为页面无响应。
        if (msg.indexOf('cancel') < 0) {
          wx.showToast({ title: '识别失败，可手动输入码内容', icon: 'none' });
        }
      }
    });
  },

  handleManual: function () {
    var code = (this.data.manualCode || '').trim();
    if (!code) {
      wx.showToast({ title: '请输入码内容', icon: 'none' });
      return;
    }
    this.resolveCode(code);
  },

  resolveCode: function (code) {
    var that = this;
    wx.showLoading({ title: '解析中' });
    api.post('/scan/resolve', { code: code }).then(function (data) {
      wx.hideLoading();
      wx.navigateTo({
        url: '/pages/task/task?code=' + encodeURIComponent(code) +
          '&data=' + encodeURIComponent(JSON.stringify(data))
      });
    }).catch(function (err) {
      wx.hideLoading();
      wx.showModal({
        title: '解析失败',
        content: err.message || '无法识别该码',
        showCancel: false
      });
    });
  }
});
