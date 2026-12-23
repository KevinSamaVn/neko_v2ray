package com.v2ray.ang.dto

data class VmessQRCode(
    var v: String = "",
    var ps: String = "",
    var add: String = "",
    var port: String = "",
    var id: String = "",
    var aid: String = "0",
    var scy: String = "",
    var net: String = "",
    var type: String = "",
    var host: String = "",
    var path: String = "",
    var tls: String = "",
    var sni: String = "",
    var alpn: String = "",
    var fp: String = "",
    var insecure: String = "",
    var vcn: String = "",
    var pcs: String = "",
    // Null when unused, so that links without Spoof SNI stay unchanged.
    var spoof: String? = null,
    var spoofMethod: String? = null,
    var spoofCount: String? = null,
    var spoofTTL: String? = null
)