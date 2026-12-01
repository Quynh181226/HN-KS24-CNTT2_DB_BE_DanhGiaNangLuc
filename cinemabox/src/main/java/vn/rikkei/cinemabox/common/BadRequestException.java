package vn.rikkei.cinemabox.common;

/** Ném ra khi tham số đầu vào không hợp lệ ngoài quy tắc @Valid (400 BAD_REQUEST). */
public class BadRequestException extends RuntimeException {

    public BadRequestException(String message) {
        super(message);
    }
}
