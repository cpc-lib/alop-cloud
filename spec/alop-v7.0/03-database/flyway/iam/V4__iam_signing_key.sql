CREATE TABLE iam_signing_key (
    kid VARCHAR(64) PRIMARY KEY,
    algorithm VARCHAR(16) NOT NULL DEFAULT 'RS256',
    public_key_pem TEXT NOT NULL,
    private_key_ciphertext TEXT NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    activated_at DATETIME(3) NULL,
    retired_at DATETIME(3) NULL,
    version INT NOT NULL DEFAULT 0,
    KEY idx_signing_key_status (status, created_at)
);
