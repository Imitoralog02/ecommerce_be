-- Optional personal details are owned by the authenticated account.
-- Existing users and sessions remain unchanged; legacy device data is not imported.
ALTER TABLE account.users ADD COLUMN birthday DATE;
ALTER TABLE account.users ADD COLUMN gender TEXT;
ALTER TABLE account.users ADD CONSTRAINT user_birthday_not_future
    CHECK (birthday IS NULL OR birthday <= CURRENT_DATE);
ALTER TABLE account.users ADD CONSTRAINT user_profile_gender
    CHECK (gender IS NULL OR gender IN ('FEMALE', 'MALE', 'OTHER'));
