package com.xingheyuzhuan.shiguangschedule.data.guet

/** Approximate IMAGE positions transcribed from the reviewed 3981x4609 schematic, not GPS. */
data class GuetBuilding(val name: String, val x: Float, val y: Float, val aliases: String = "")

object GuetBuildings {
    const val SOURCE_DATE = "2023-07-01"
    val entries = listOf(
        GuetBuilding("第一教学楼", .500f, .328f, "1教 一教"),
        GuetBuilding("第二教学楼", .550f, .308f, "2教 二教"),
        GuetBuilding("第三教学楼", .550f, .327f, "3教 三教 外国语学院"),
        GuetBuilding("第四教学楼", .327f, .334f, "4教 四教"),
        GuetBuilding("第五教学楼", .434f, .382f, "5教 五教"),
        GuetBuilding("第六教学楼", .454f, .392f, "6教 六教"),
        GuetBuilding("第七教学楼", .406f, .421f, "7教 七教 商学院 数字经济学院"),
        GuetBuilding("第八教学楼", .437f, .447f, "8教 八教 马克思主义学院"),
        GuetBuilding("第九教学楼", .461f, .481f, "9教 九教"),
        GuetBuilding("第十教学楼", .443f, .501f, "10教 十教"),
        GuetBuilding("第十一教学楼", .495f, .478f, "11教 十一教 生命与环境科学学院"),
        GuetBuilding("第十二教学楼", .517f, .647f, "12教 十二教"),
        GuetBuilding("第十三教学楼", .496f, .626f, "13教 十三教"),
        GuetBuilding("第十四教学楼", .510f, .668f, "14教 十四教"),
        GuetBuilding("第十五教学楼", .431f, .658f, "15教 十五教"),
        GuetBuilding("第十六教学楼", .507f, .522f, "16教 十六教 智慧教室"),
        GuetBuilding("第十七教学楼", .507f, .542f, "17教 十七教 智慧教室"),
        GuetBuilding("第十八教学楼", .591f, .485f, "18教 十八教 办公大楼"),
        GuetBuilding("第十九教学楼", .582f, .512f, "19教 十九教 会议中心"),
        GuetBuilding("图书馆", .514f, .410f),
        GuetBuilding("行政楼", .389f, .710f),
        GuetBuilding("科技楼", .596f, .725f),
        GuetBuilding("信息与通信学院", .550f, .345f),
        GuetBuilding("球类馆", .278f, .322f),
        GuetBuilding("体育馆", .268f, .544f, "深圳"),
        GuetBuilding("南门", .557f, .768f),
        GuetBuilding("西门", .202f, .788f),
        GuetBuilding("北门", .425f, .161f),
        GuetBuilding("东门", .764f, .188f)
    )
    fun search(query: String): List<GuetBuilding> {
        val key = query.trim()
        return entries.filter { key.isEmpty() || it.name.contains(key, true) || it.aliases.split(' ').any { alias -> alias.contains(key, true) } }
    }
    fun focus(building: GuetBuilding, width: Float, height: Float): GuetCampusMapViewport {
        if (width <= 0 || height <= 0) return GuetCampusMapViewport()
        val fit = minOf(width / GuetCampusMapViewport.IMAGE_WIDTH, height / GuetCampusMapViewport.IMAGE_HEIGHT)
        val scale = 3f
        val imageWidth = GuetCampusMapViewport.IMAGE_WIDTH * fit * scale
        val imageHeight = GuetCampusMapViewport.IMAGE_HEIGHT * fit * scale
        return GuetCampusMapViewport().transform(scale,
            (.5f - building.x) * imageWidth,
            (.5f - building.y) * imageHeight, width, height)
    }
}
