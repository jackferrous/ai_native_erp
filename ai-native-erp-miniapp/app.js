App({
  globalData: {
    appName: 'ERP 扫码作业',
    user: null,
    token: ''
  },

  onLaunch: function () {
    var token = wx.getStorageSync('erp_token');
    var user = wx.getStorageSync('erp_user');
    if (token && user) {
      this.globalData.token = token;
      this.globalData.user = user;
    }
  },

  // 保存登录态
  setLogin: function (token, user) {
    this.globalData.token = token;
    this.globalData.user = user;
    wx.setStorageSync('erp_token', token);
    wx.setStorageSync('erp_user', user);
  },

  // 退出登录
  logout: function () {
    this.globalData.token = '';
    this.globalData.user = null;
    wx.removeStorageSync('erp_token');
    wx.removeStorageSync('erp_user');
  },

  // 是否已登录
  isLogin: function () {
    return !!(this.globalData.token && wx.getStorageSync('erp_token'));
  }
});
