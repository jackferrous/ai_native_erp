// 后端服务配置：默认指向本机局域网 ERP 后端（8766）。
// 真机预览需在开发者工具勾选"不校验合法域名"，或在小程序后台配置合法域名。
// 可在「我的 - 服务地址」中临时修改，保存后写入本地缓存。
//
// 本地环境说明：
// - 二维码内容（打开链接）由后端 qrcode.base-url 决定，当前为 http://192.168.0.107:5175；
// - 小程序 API 默认仍用局域网 IP（真机 localhost 指向手机自身，连不通 PC）；
// - 在微信开发者工具/模拟器联调时，可把 DEFAULT_BASE_URL 切到 LOCALHOST_BASE_URL。

const DEFAULT_BASE_URL = 'http://192.168.0.107:8766/api/v1';
// 本地模拟器联调用（真机不可用）：localhost 指向运行小程序的设备本身
const LOCALHOST_BASE_URL = 'http://localhost:8766/api/v1';

function getBaseUrl() {
  const saved = wx.getStorageSync('erp_base_url');
  return saved ? String(saved).replace(/\/$/, '') : DEFAULT_BASE_URL;
}

function setBaseUrl(url) {
  wx.setStorageSync('erp_base_url', String(url).replace(/\/$/, ''));
}

module.exports = {
  getBaseUrl: getBaseUrl,
  setBaseUrl: setBaseUrl,
  DEFAULT_BASE_URL: DEFAULT_BASE_URL,
  LOCALHOST_BASE_URL: LOCALHOST_BASE_URL
};
