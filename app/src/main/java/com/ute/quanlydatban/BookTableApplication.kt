package com.ute.quanlydatban

import android.app.Application
import android.content.Context
import com.ute.quanlydatban.util.SeedData

class BookTableApplication : Application() {

    companion object {
        lateinit var appContext: Context
            private set
    }

    override fun onCreate() {
        super.onCreate()
        appContext = applicationContext
        // TẠM, xóa sau khi nạp xong.
        SeedData.updateRestaurantImages()
    }
}
