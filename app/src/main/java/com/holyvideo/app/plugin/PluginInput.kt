package com.holyvideo.app.plugin

class PluginInputException(
    message: String,
    val userFacing: String? = message,
) : IllegalArgumentException(message)
