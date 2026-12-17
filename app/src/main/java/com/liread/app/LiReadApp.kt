package com.liread.app

import android.app.Application
import com.liread.app.data.Graph
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class LiReadApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Graph.init(this)
        // PDF 文本抽取需要初始化 PDFBox 的资源加载器
        PDFBoxResourceLoader.init(this)
    }
}