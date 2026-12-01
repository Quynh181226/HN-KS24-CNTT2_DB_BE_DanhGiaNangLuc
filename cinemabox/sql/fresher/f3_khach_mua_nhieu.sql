-- F3. Khách mua nhiều vé (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;
select c.full_name,
       c.email,
       sum(n.quantity) as tong_ve
from customers c2
join bookings b on b.customer_id=c.id
where b.status='CONFIRMED'
group by c.id, c.full_name, c.email
having sum(b.quantity)>=6
order by tong_ve desc, c.email asc;

