// 统一 API 客户端：对接现有 ERP 后端（8766），携带 X-Auth-Token。
// 所有请求返回 Promise，resolve 为响应 data 字段，reject 带可读错误。

var config = require('./config');

function request(path, method, data) {
  return new Promise(function (resolve, reject) {
    var token = wx.getStorageSync('erp_token') || '';
    wx.request({
      url: config.getBaseUrl() + path,
      method: method || 'GET',
      data: data || {},
      header: {
        'Content-Type': 'application/json;charset=utf-8',
        'X-Auth-Token': token
      },
      timeout: 20000,
      success: function (res) {
        var body = res.data;
        if (res.statusCode >= 200 && res.statusCode < 300 && body && body.code === '0') {
          resolve(body.data);
        } else {
          var msg = body && body.message ? body.message : ('请求失败 HTTP ' + res.statusCode);
          reject(new Error(msg));
        }
      },
      fail: function (err) {
        reject(new Error(err.errMsg || '网络异常，请检查服务地址'));
      }
    });
  });
}

function get(path, data) { return request(path, 'GET', data); }
function post(path, data) { return request(path, 'POST', data); }

module.exports = {
  request: request,
  get: get,
  post: post,
  login: function (username, password) {
    return post('/auth/login', { username: username, password: password });
  },
  me: function () { return get('/auth/me'); }
};
