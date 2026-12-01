-- F2. Số phim và số vé theo thể loại (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;
select m.genre,
       count(distinct m.id) as so_phim,
       coalesce(sum(case when b.status='CONFIRMED' then b.quantity else 0 end ), 0) as so_ve
from movies m
left join showtimes s on s.movie_id=m.id
left join bookings b on b.showtime_id=s.id
group by m.genre
order by so_ve desc, m.genre asc;