package zw.co.tinytoes.app

data class NativeAttendanceRecord(
    val learnerId: String,
    val fullName: String,
    val className: String,
    val status: String,
    val notes: String = "",
    val date: String = ""
)
