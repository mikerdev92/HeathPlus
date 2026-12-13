CREATE TABLE credentials (
    id            BIGINT IDENTITY(1,1) PRIMARY KEY,
    user_id       BIGINT        NOT NULL,
    email         NVARCHAR(320) NOT NULL,
    password_hash VARCHAR(100)  NOT NULL,
    roles         VARCHAR(200)  NOT NULL DEFAULT 'USER',
    enabled       BIT           NOT NULL DEFAULT 1,
    created_at    DATETIME2     NOT NULL,
    CONSTRAINT uq_credentials_user_id UNIQUE (user_id),
    CONSTRAINT uq_credentials_email UNIQUE (email)
);
