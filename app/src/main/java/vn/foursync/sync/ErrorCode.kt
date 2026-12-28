package vn.foursync.sync

/** How far an error reaches. */
enum class Reach { RETRY, FILE, RUN }

/** Every error the app can report. The id is what people see in the log and send back to us. */
enum class ErrorCode(val id: String, val text: String, val reach: Reach) {
    NETWORK_LOST("NET-01", "Mất kết nối tới Immich. Kiểm tra mạng và Tailscale.", Reach.RETRY),
    TIMEOUT("NET-02", "Immich không trả lời kịp.", Reach.RETRY),
    CANCELLED("RUN-01", "Tạm dừng giữa chừng, do bấm Dừng hoặc mất mạng. Ảnh trên máy vẫn giữ nguyên.", Reach.RUN),
    TOO_MANY_ERRORS("RUN-02", "Dừng lại vì nhiều file liên tiếp bị lỗi.", Reach.RUN),

    BAD_REQUEST("IMMICH-400", "Immich từ chối yêu cầu.", Reach.FILE),
    BAD_KEY("IMMICH-401", "API key không đúng.", Reach.RUN),
    NO_PERMISSION("IMMICH-403", "API key thiếu quyền.", Reach.RUN),
    TOO_LARGE("IMMICH-413", "Server hoặc proxy từ chối vì file quá lớn.", Reach.FILE),
    SERVER_ERROR("IMMICH-500", "Immich gặp lỗi bên trong.", Reach.FILE),
    SERVER_BUSY("IMMICH-503", "Immich đang bận hoặc đang khởi động.", Reach.RETRY),
    NOT_IMMICH("IMMICH-01", "Địa chỉ này không phải server Immich.", Reach.RUN),
    REDIRECTED("IMMICH-02", "Server chuyển sang địa chỉ khác. Hãy nhập thẳng địa chỉ đó.", Reach.RUN),

    NOT_CONFIRMED("SAVE-01", "Immich chưa xác nhận đã lưu file này.", Reach.FILE),
    IN_TRASH("SAVE-02", "Ảnh này đang nằm trong thùng rác của Immich.", Reach.FILE),
    NOT_IN_ALBUM("SAVE-03", "Đã tải lên nhưng chưa vào được album.", Reach.FILE),
    ALBUM_GONE("SAVE-04", "Không tìm thấy album trên Immich. Hãy sửa nhóm và chọn lại album.", Reach.FILE),

    FILE_UNREADABLE("FILE-01", "Không đọc được file trên điện thoại.", Reach.FILE),
    FILE_CHANGED("FILE-02", "File thay đổi trong lúc xử lý.", Reach.FILE),
    FILE_EMPTY("FILE-03", "File rỗng.", Reach.FILE),

    DELETE_FAILED("DELETE-01", "Android không mở được hộp thoại xóa.", Reach.RUN),
    UNEXPECTED("APP-01", "Lỗi không lường trước trong ứng dụng.", Reach.RUN),
}

class SyncError(val code: ErrorCode, val detail: String = "", cause: Throwable? = null) :
    Exception("${code.id} ${code.text} $detail".trim(), cause)
