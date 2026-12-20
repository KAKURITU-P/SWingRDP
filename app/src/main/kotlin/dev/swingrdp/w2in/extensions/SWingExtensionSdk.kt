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
              getState: function () { return call('display.getState', {}); }
            }),
            menu: Object.freeze({
              open: function () { return call('menu.open', {}); }
            })
          });
        })();
    """.trimIndent()
}
