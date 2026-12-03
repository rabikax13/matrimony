CREATE INDEX profiles_search_recent_idx ON profiles (created_at DESC, id DESC)
    WHERE approval_status = 'APPROVED';

CREATE INDEX profiles_search_city_recent_idx ON profiles (lower(city), created_at DESC, id DESC)
    WHERE approval_status = 'APPROVED';

CREATE INDEX profiles_search_birth_date_idx ON profiles (date_of_birth)
    WHERE approval_status = 'APPROVED';
