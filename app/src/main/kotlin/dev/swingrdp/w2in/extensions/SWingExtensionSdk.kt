// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in.extensions

/**
 * The experimental SWingRDP extension SDK served from the reserved runtime
 * namespace. Loading it does not grant a permission.
 */
internal object SWingExtensionSdk {
    const val PATH = "/__w2in/swing-api.js"

    val SCRIPT: String = """
        (function () {
          'use strict';
          if (window.SWingAPI) return;
          var sequence = 0;
          var listeners = Object.create(null);
          function call(method, params) {
            return new Promise(function (resolve, reject) {
              var bridge = window.SWingNative;
              if (!bridge || typeof bridge.post !== 'function') {
                reject({ code: 'NOT_SUPPORTED' });
                return;
              }
              var requestId = String(++sequence);
              var request = JSON.stringify({
                v: '1.0', method: method, requestId: requestId, params: params || {}
              });
              var raw;
              try { raw = bridge.post(request); }
              catch (_) { reject({ code: 'BRIDGE_ERROR' }); return; }
              var response;
              try { response = JSON.parse(raw); }
              catch (_) { reject({ code: 'BRIDGE_ERROR' }); return; }
              if (response && response.ok) resolve(response.result || { status: 'accepted' });
              else reject((response && response.error) || { code: 'BRIDGE_ERROR' });
            });
          }
          function invalid(name) {
            return Promise.reject({ code: 'INVALID_ARGUMENT', message: name + ' must be a finite number' });
          }
          function finite(name, value) {
            return typeof value === 'number' && isFinite(value);
          }
          function devicePixelRatio() {
            var value = window.devicePixelRatio;
            return (typeof value === 'number' && isFinite(value) && value >= 0.5 && value <= 4)
              ? value : 1.0;
          }
          function on(type, callback) {
            if (typeof callback !== 'function') return function () {};
            var list = listeners[type] || (listeners[type] = []);
            list.push(callback);
            return function () {
              var index = list.indexOf(callback);
              if (index >= 0) list.splice(index, 1);
            };
          }
          function emit(type, payload) {
            var list = listeners[type];
            if (!list) return;
            list.slice().forEach(function (callback) {
              try { callback(payload); } catch (_) {}
            });
          }
          var overlay = Object.freeze({
            getState: function () { return call('display.overlay.getState', {}); },
            requestLayout: function (options) {
              options = options || {};
              var mode = options.mode || 'auto';
              if (['auto', 'overlay', 'split'].indexOf(mode) < 0) return invalid('mode');
              var params = { mode: mode, devicePixelRatio: devicePixelRatio() };
              if (options.preferredInsetsCss) {
                var insets = options.preferredInsetsCss;
                var names = ['left', 'top', 'right', 'bottom'];
                for (var i = 0; i < names.length; i++) {
                  var name = names[i];
                  if (!finite(name, insets[name]) || insets[name] < 0) return invalid(name);
                }
                params.preferredInsetsCss = {
                  left: insets.left, top: insets.top,
                  right: insets.right, bottom: insets.bottom
                };
              }
              return call('display.overlay.requestLayout', params);
            },
            release: function () { return call('display.overlay.release', {}); },
            toCss: function (rect) {
              var ratio = devicePixelRatio();
              return {
                left: rect.left / ratio, top: rect.top / ratio,
                right: rect.right / ratio, bottom: rect.bottom / ratio,
                width: rect.width / ratio, height: rect.height / ratio
              };
            }
          });
          window.SWingAPI = Object.freeze({
            version: '1.0',
            isAvailable: !!(window.SWingNative && window.SWingNative.post),
            describe: function () { return call('describe', {}); },
            display: Object.freeze({
              zoomBy: function (factor) {
                if (!finite('factor', factor)) return invalid('factor');
                return call('display.zoomBy', { factor: factor });
              },
              panBy: function (dxRatio, dyRatio) {
                if (!finite('dxRatio', dxRatio)) return invalid('dxRatio');
                if (!finite('dyRatio', dyRatio)) return invalid('dyRatio');
                return call('display.panBy', { dxRatio: dxRatio, dyRatio: dyRatio });
              },
              reset: function () { return call('display.reset', {}); },
              getState: function () { return call('display.getState', {}); },
              overlay: overlay
            }),
            menu: Object.freeze({
              open: function () { return call('menu.open', {}); }
            }),
            on: on,
            off: function (type, callback) {
              var list = listeners[type];
              if (!list) return;
              var index = list.indexOf(callback);
              if (index >= 0) list.splice(index, 1);
            },
            _event: function (json) {
              var event;
              try { event = JSON.parse(json); } catch (_) { return; }
              if (event && typeof event.type === 'string') emit(event.type, event);
            }
          });
        })();
    """.trimIndent()
}
