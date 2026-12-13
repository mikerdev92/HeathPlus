CREATE TABLE user_profiles (
    id           BIGINT IDENTITY(1,1) PRIMARY KEY,
    email        NVARCHAR(320) NOT NULL,
    display_name NVARCHAR(100) NOT NULL,
    locale       VARCHAR(10)   NOT NULL DEFAULT 'en',
    status       VARCHAR(20)   NOT NULL DEFAULT 'ACTIVE',
    created_at   DATETIME2     NOT NULL,
    version      BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT uq_user_profiles_email UNIQUE (email)
);

CREATE INDEX ix_user_profiles_display_name ON user_profiles (display_name);
CREATE INDEX ix_user_profiles_status ON user_profiles (status);
