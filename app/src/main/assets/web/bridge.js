/* Platform transport only; request correlation and errors remain in app.js. */
(function (root) {
  'use strict';
  root.CampusTransport = {
    send: function (channel, path, body, id) {
      if (channel !== 'data' && channel !== 'native') throw new Error('Unknown bridge channel');
      var android = channel === 'data' ? root.Android : root.Native;
      if (android && typeof android.api === 'function') {
        android.api(path, body ? JSON.stringify(body) : '', id);
        return;
      }
      var ios = root.webkit && root.webkit.messageHandlers && root.webkit.messageHandlers.campus;
      if (ios && typeof ios.postMessage === 'function') {
        ios.postMessage({ version: 1, channel: channel, path: path, body: body || {}, id: id });
        return;
      }
      throw new Error('不在支持的 App 内运行');
    }
  };
})(window);
