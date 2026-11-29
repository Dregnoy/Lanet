package com.lanettirr.controller

object NodeBridge {
    init {
        System.loadLibrary("native-lib")
        System.loadLibrary("node")
    }

    external fun startNodeWithArguments(arguments: Array<String>): Int
}
