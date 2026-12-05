var api = require('../../utils/api');
var config = require('../../utils/config');

var app = getApp();

Page({
  data: {
    username: 'admin',
    password: 'Admin@123',
    baseUrl: '',
    loading: false,
    error: ''
  },

  onLoad: function () {
    this.setData({ baseUrl: config.getBaseUrl() });
  },

  onUsername: function (e) { this.setData({ username: e.detail.value }); },
  onPassword: function (e) { this.setData({ password: e.detail.value }); },
  onBaseUrl: function (e) { this.setData({ baseUrl: e.detail.value }); },

  handleLogin: function () {
    var that = this;
    var username = (this.data.username || '').trim();
    var password = this.data.password || '';
    var baseUrl = (this.data.baseUrl || '').trim();
    if (!username || !password) {
      this.setData({ error: '请输入账号和密码' });
      return;
    }
    if (baseUrl) config.setBaseUrl(baseUrl);
    this.setData({ loading: true, error: '' });
    api.login(username, password).then(function (data) {
      app.setLogin(data.token, data.user);
      wx.showToast({ title: '登录成功', icon: 'success' });
      setTimeout(function () {
        wx.reLaunch({ url: '/pages/index/index' });
      }, 500);
    }).catch(function (err) {
      that.setData({ loading: false, error: err.message || '登录失败' });
    });
  }
});
