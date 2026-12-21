package com.xingheyuzhuan.shiguangschedule.data.guet

data class GuetLibraryBook(
    val recno: String,
    val title: String,
    val meta: List<Pair<String, String>> = emptyList()
)

data class GuetLibraryHolding(
    val bookId: String,
    val barcode: String,
    val callNo: String,
    val status: String,
    val location: String,
    val cirType: String
)

interface GuetLibraryService {
    suspend fun search(keyword: String, page: Int = 1): Result<List<GuetLibraryBook>>
    suspend fun holdings(recno: String): Result<List<GuetLibraryHolding>>
    suspend fun shelfPosition(barcode: String): Result<String>
}

object GuetLibraryServiceRegistry {
    var service: GuetLibraryService? = null
}
