var config = require('../../utils/config');

var app = getApp();

Page({
  data: {
    isLogin: false,
    realName: '未登录',
    roleName: '',
    dept: '',
    avatarLetter: '?',
    baseUrl: ''
  },

  onShow: function () {
    var user = app.globalData.user || wx.getStorageSync('erp_user') || {};
    var realName = user.real_name || user.username || '未登录';
    this.setData({
      isLogin: app.isLogin(),
      realName: realName,
      roleName: user.role_name || user.role_code || '',
      dept: user.dept || '',
      avatarLetter: realName.charAt(0),
      baseUrl: config.getBaseUrl()
    });
  },

  onBaseUrl: function (e) { this.setData({ baseUrl: e.detail.value }); },

  saveBaseUrl: function () {
    var url = (this.data.baseUrl || '').trim();
    if (!url) {
      wx.showToast({ title: '地址不能为空', icon: 'none' });
      return;
    }
    config.setBaseUrl(url);
    wx.showToast({ title: '已保存', icon: 'success' });
  },

  goQrcode: function () { wx.navigateTo({ url: '/pages/qrcode/qrcode' }); },
  goScan: function () { wx.switchTab({ url: '/pages/scan/scan' }); },

  handleLogout: function () {
    var that = this;
    wx.showModal({
      title: '退出登录',
      content: '确认退出当前账号？',
      success: function (res) {
        if (res.confirm) {
          app.logout();
          that.setData({ isLogin: false, realName: '未登录', avatarLetter: '?' });
          wx.showToast({ title: '已退出', icon: 'success' });
        }
      }
    });
  }
});
