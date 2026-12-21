package com.xingheyuzhuan.shiguangschedule.data.guet

import android.content.Context
import android.content.Intent
import com.xingheyuzhuan.shiguangschedule.GuetPortalActivity
import org.koin.core.annotation.Single

/** Platform entrances; electricity runs verification then a native cookie-bearing GET. */
@Single(createdAtStart = true)
class GuetCampusPlatformAndroid(private val context: Context) : GuetCampusPlatform {
    init { GuetCampusPlatformRegistry.service = this }

    override fun openPortal(portal: GuetServicePortal): Boolean = runCatching {
        val activity = when (portal) {
            GuetServicePortal.UNDERGRADUATE_CAS -> com.xingheyuzhuan.shiguangschedule.GuetUndergraduateCasActivity::class.java
            GuetServicePortal.UNDERGRADUATE_LDAP -> com.xingheyuzhuan.shiguangschedule.GuetUndergraduateLdapActivity::class.java
            GuetServicePortal.LEGACY_ACADEMIC -> com.xingheyuzhuan.shiguangschedule.GuetLegacyAcademicActivity::class.java
            GuetServicePortal.POSTGRADUATE_CAS -> com.xingheyuzhuan.shiguangschedule.GuetPostgraduateCasActivity::class.java
            GuetServicePortal.POSTGRADUATE_DIRECT -> com.xingheyuzhuan.shiguangschedule.GuetPostgraduateDirectActivity::class.java
            GuetServicePortal.COURSES -> com.xingheyuzhuan.shiguangschedule.GuetCoursesActivity::class.java
            GuetServicePortal.CLASSROOM -> com.xingheyuzhuan.shiguangschedule.GuetClassroomPortalActivity::class.java
            GuetServicePortal.ELECTRICITY_PAYMENT -> null
        }
        val intent = if (activity != null) Intent(context, activity)
            else Intent(Intent.ACTION_VIEW, android.net.Uri.parse(portal.url)).addCategory(Intent.CATEGORY_BROWSABLE)
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    override fun openElectricityQuery(roomCode: String): Boolean = runCatching {
        val code = roomCode.trim()
        if (!GuetElectricityRequest.validCode(code)) return false
        context.startActivity(Intent(context, com.xingheyuzhuan.shiguangschedule.GuetElectricityActivity::class.java)
            .putExtra(com.xingheyuzhuan.shiguangschedule.GuetElectricityActivity.ROOM_CODE, code)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    override fun openBuildingSearch(building: GuetBuilding): Boolean = runCatching {
        require(building in GuetBuildings.entries)
        val query = android.net.Uri.encode("桂林电子科技大学 花江校区 ${building.name}")
        context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0?q=$query"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    override fun openCoordinateMarker(provider: GuetMapProvider, coordinate: GuetMapCoordinate, title: String): Boolean = runCatching {
        val uri = GuetMapHandoff.uri(provider, coordinate, title, "com.guet.shiguangschedule")
            ?: return false
        val packageName = when (provider) {
            GuetMapProvider.AMAP -> "com.autonavi.minimap"
            GuetMapProvider.BAIDU -> "com.baidu.BaiduMap"
        }
        context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(uri))
            .setPackage(packageName).addCategory(Intent.CATEGORY_DEFAULT).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    override fun openExternalUrl(url: String): Boolean = runCatching {
        val parsed = java.net.URI(url.trim())
        val host = parsed.host?.lowercase() ?: return false
        require(parsed.scheme.equals("https", ignoreCase = true) && host in GuetCommonWebsites.allowedHosts)
        context.startActivity(
            Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url.trim()))
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.isSuccess
}
