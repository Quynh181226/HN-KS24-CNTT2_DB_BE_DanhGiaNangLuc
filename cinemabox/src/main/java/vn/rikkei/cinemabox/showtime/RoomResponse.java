package vn.rikkei.cinemabox.showtime;

/** DTO thông tin phòng chiếu kèm tổng số suất chiếu. */
public record RoomResponse(
        Long id,
        String name,
        Integer totalSeats,
        long showtimeCount) {

    public static RoomResponse from(Room room, long showtimeCount) {
        return new RoomResponse(room.getId(), room.getName(), room.getTotalSeats(), showtimeCount);
    }
}
