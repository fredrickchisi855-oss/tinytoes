package zw.co.tinytoes.app

data class NativeBranch(
    val id: String,
    val name: String,
    val status: String,
    val address: String = "",
    val phone: String = "",
    val email: String = ""
)

data class NativeLearner(
    val id: String,
    val branchId: String?,
    val fullName: String,
    val dateOfBirth: String?,
    val guardianName: String?,
    val guardianPhone: String?,
    val className: String?,
    val enrollmentDate: String?,
    val status: String
)

data class NativeStaffUser(
    val id: String,
    val fullName: String,
    val username: String,
    val role: String,
    val branchId: String?,
    val active: Boolean
)
