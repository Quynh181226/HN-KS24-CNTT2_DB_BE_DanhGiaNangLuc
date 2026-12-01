-- I3. Vé đã xác nhận của khách GOLD (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;
select b.id as booking_id,
       c.full_name,
       m.title,
       b.total_amount
from bookings b
join customers c on b.customer_id=c.id
join showtimes s on b.showtime_id=s.id
join movies m on s.movie_id=m.id
where b.status='CONFIRMED' and c.member_level='GOLD'
order by b.total_amount desc, b.id asc;