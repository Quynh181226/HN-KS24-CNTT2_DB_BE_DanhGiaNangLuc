-- F1. Lệnh CREATE TABLE employees (xem đề). Chỉ tạo bảng employees, không sửa bảng có sẵn.
create table employees(
    id bigint primary key auto_increment,
    full_name varchar(100) not null,
    email varchar(150) not null,
    role enum('CASHIER', 'MANAGER', 'TECHNICIAN') NOT NULL,
    room_id bigint null,
    salary bigint not null,
    hired_at date not null default (current_date),

    constraint uk_employees_email unique (email),
    constraint chk_employees_salary check (salary>=4000000),
    constraint fk_employees_room foreign key (room_id) references rooms(id)
);
