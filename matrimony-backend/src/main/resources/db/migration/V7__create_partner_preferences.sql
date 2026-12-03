CREATE TABLE partner_preferences (
    id UUID PRIMARY KEY,
    profile_id UUID NOT NULL UNIQUE REFERENCES profiles(id) ON DELETE CASCADE,
    preferred_gender VARCHAR(30) CHECK (preferred_gender IN ('FEMALE', 'MALE')),
    min_age INTEGER CHECK (min_age >= 18),
    max_age INTEGER CHECK (max_age >= 18),
    min_height_cm INTEGER CHECK (min_height_cm BETWEEN 1 AND 300),
    max_height_cm INTEGER CHECK (max_height_cm BETWEEN 1 AND 300),
    preferred_city VARCHAR(100),
    preferred_education VARCHAR(150),
    preferred_marital_status VARCHAR(50),
    CHECK (min_age <= max_age),
    CHECK (min_height_cm <= max_height_cm)
);
