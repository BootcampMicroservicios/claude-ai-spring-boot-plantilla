CREATE TABLE persons (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    version    BIGINT       NOT NULL DEFAULT 0,
    first_name VARCHAR(100) NOT NULL,
    last_name  VARCHAR(100) NOT NULL,
    email      VARCHAR(255) NOT NULL,
    phone      VARCHAR(50),
    birth_date DATE,
    address    VARCHAR(255),
    city       VARCHAR(100),
    country    VARCHAR(100),
    CONSTRAINT uk_persons_email UNIQUE (email)
);
