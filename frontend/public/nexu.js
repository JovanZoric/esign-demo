(function () {
  var BASE_URL = 'https://localhost:9889/rest/';

  function toErrorPayload(error, operation) {
    if (!error) {
      return { operation: operation, message: 'Unknown NexU error' };
    }
    if (typeof error === 'string') {
      return { operation: operation, message: error };
    }
    return {
      operation: operation,
      message: error.message || 'NexU request failed',
      details: error,
    };
  }

  function normalizeDigest(digestAlgo) {
    if (!digestAlgo) {
      return 'SHA-256';
    }
    var upper = String(digestAlgo).toUpperCase();
    if (upper === 'SHA256') {
      return 'SHA-256';
    }
    if (upper === 'SHA512') {
      return 'SHA-512';
    }
    return digestAlgo;
  }

  function callUrl(service, data, successCallback, errorCallback) {
    fetch(BASE_URL + service, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json; charset=utf-8',
      },
      body: JSON.stringify(data),
    })
      .then(function (response) {
        if (!response.ok) {
          return response
            .text()
            .then(function (text) {
              throw new Error('HTTP ' + response.status + ': ' + text);
            });
        }
        return response.json();
      })
      .then(function (result) {
        if (typeof successCallback === 'function') {
          successCallback(result);
        }
      })
      .catch(function (error) {
        if (typeof errorCallback === 'function') {
          errorCallback(toErrorPayload(error, service));
        }
      });
  }

  window.nexu_get_certificates = function (successCallback, errorCallback) {
    callUrl('certificates', {}, successCallback, errorCallback);
  };

  window.nexu_sign_with_token_infos = function (
    tokenId,
    keyId,
    dataToSign,
    digestAlgo,
    successCallback,
    errorCallback
  ) {
    var payload = {
      tokenId: { id: tokenId },
      keyId: keyId,
      toBeSigned: { bytes: dataToSign },
      digestAlgorithm: normalizeDigest(digestAlgo),
    };
    callUrl('sign', payload, successCallback, errorCallback);
  };

  window.nexu_sign = function (dataToSign, digestAlgo, successCallback, errorCallback) {
    var payload = {
      dataToSign: dataToSign,
      digestAlgo: normalizeDigest(digestAlgo),
    };
    callUrl('sign', payload, successCallback, errorCallback);
  };

  window.nexu_get_identity_info = function (successCallback, errorCallback) {
    callUrl('identityInfo', {}, successCallback, errorCallback);
  };
})();
