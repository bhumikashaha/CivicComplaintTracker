CREATE DATABASE IF NOT EXISTS civic_complaint_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE civic_complaint_db;

CREATE TABLE departments (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    description VARCHAR(255),
    CONSTRAINT uk_departments_name UNIQUE (name)
);

CREATE TABLE wards (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    area VARCHAR(150),
    center_lat DOUBLE,
    center_lng DOUBLE,
    CONSTRAINT uk_wards_name UNIQUE (name)
);

CREATE TABLE categories (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    description VARCHAR(255),
    department_id BIGINT NOT NULL,
    CONSTRAINT uk_categories_name UNIQUE (name),
    CONSTRAINT fk_categories_department FOREIGN KEY (department_id) REFERENCES departments(id)
);

CREATE TABLE users (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(50) NOT NULL,
    email VARCHAR(100) NOT NULL,
    password VARCHAR(100) NOT NULL,
    full_name VARCHAR(100) NOT NULL,
    phone VARCHAR(15),
    role VARCHAR(20) NOT NULL,
    account_status VARCHAR(20) NOT NULL,
    officer_level VARCHAR(20),
    department_id BIGINT NULL,
    ward_id BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_users_username UNIQUE (username),
    CONSTRAINT uk_users_email UNIQUE (email),
    CONSTRAINT fk_users_department FOREIGN KEY (department_id) REFERENCES departments(id),
    CONSTRAINT fk_users_ward FOREIGN KEY (ward_id) REFERENCES wards(id),
    INDEX idx_users_role (role)
);

CREATE TABLE sla_settings (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    priority VARCHAR(20) NOT NULL,
    resolution_hours INT NOT NULL,
    CONSTRAINT uk_sla_priority UNIQUE (priority)
);

CREATE TABLE complaints (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tracking_id VARCHAR(30) NOT NULL,
    citizen_id BIGINT NOT NULL,
    title VARCHAR(150) NOT NULL,
    description TEXT NOT NULL,
    category_id BIGINT NOT NULL,
    department_id BIGINT NOT NULL,
    ward_id BIGINT NULL,
    address VARCHAR(255),
    latitude DOUBLE,
    longitude DOUBLE,
    priority VARCHAR(20) NOT NULL,
    priority_reason VARCHAR(500),
    status VARCHAR(20) NOT NULL,
    assigned_officer_id BIGINT NULL,
    escalation_level INT NOT NULL DEFAULT 0,
    escalated_to_admin BIT(1) NOT NULL DEFAULT 0,
    sla_deadline DATETIME(6),
    photo_path VARCHAR(255),
    resolution_photo_path VARCHAR(255),
    resolution_remarks TEXT,
    ai_photo_label VARCHAR(100),
    ai_photo_note VARCHAR(500),
    ai_used BIT(1) NOT NULL DEFAULT 0,
    possible_duplicate_ids VARCHAR(255),
    merged_into_id BIGINT NULL,
    duplicate_count INT NOT NULL DEFAULT 0,
    rating INT NULL,
    feedback VARCHAR(1000),
    reopen_count INT NOT NULL DEFAULT 0,
    reject_reason VARCHAR(500),
    created_at DATETIME(6) NOT NULL,
    assigned_at DATETIME(6),
    resolved_at DATETIME(6),
    closed_at DATETIME(6),
    updated_at DATETIME(6),
    CONSTRAINT uk_complaints_tracking UNIQUE (tracking_id),
    CONSTRAINT fk_complaints_citizen FOREIGN KEY (citizen_id) REFERENCES users(id),
    CONSTRAINT fk_complaints_category FOREIGN KEY (category_id) REFERENCES categories(id),
    CONSTRAINT fk_complaints_department FOREIGN KEY (department_id) REFERENCES departments(id),
    CONSTRAINT fk_complaints_ward FOREIGN KEY (ward_id) REFERENCES wards(id),
    CONSTRAINT fk_complaints_officer FOREIGN KEY (assigned_officer_id) REFERENCES users(id),
    CONSTRAINT fk_complaints_merged FOREIGN KEY (merged_into_id) REFERENCES complaints(id),
    INDEX idx_complaints_status (status),
    INDEX idx_complaints_ward (ward_id),
    INDEX idx_complaints_category (category_id),
    INDEX idx_complaints_officer (assigned_officer_id),
    INDEX idx_complaints_sla (sla_deadline),
    INDEX idx_complaints_created (created_at),
    INDEX idx_complaints_location (latitude, longitude)
);

CREATE TABLE complaint_timeline (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    complaint_id BIGINT NOT NULL,
    action_type VARCHAR(30) NOT NULL,
    status_after VARCHAR(20),
    remarks VARCHAR(1000),
    actor_name VARCHAR(100),
    actor_role VARCHAR(20),
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_timeline_complaint FOREIGN KEY (complaint_id) REFERENCES complaints(id),
    INDEX idx_timeline_complaint (complaint_id)
);