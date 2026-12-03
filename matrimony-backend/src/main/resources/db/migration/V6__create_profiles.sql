CREATE TABLE profiles (
    id UUID PRIMARY KEY,
    account_id UUID NOT NULL UNIQUE REFERENCES accounts(id) ON DELETE CASCADE,
    full_name VARCHAR(150) NOT NULL,
    gender VARCHAR(30) NOT NULL CHECK (gender IN ('FEMALE', 'MALE')),
    date_of_birth DATE NOT NULL,
    marital_status VARCHAR(50) NOT NULL,
    height_cm INTEGER NOT NULL CHECK (height_cm BETWEEN 1 AND 300),
    city VARCHAR(100) NOT NULL,
    education VARCHAR(150) NOT NULL,
    occupation VARCHAR(150) NOT NULL,
    annual_income NUMERIC(12, 2) CHECK (annual_income >= 0),
    about_me TEXT,
    approval_status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
