CREATE TABLE blog.trial_ai_image_usage (
    account_id bigint NOT NULL REFERENCES blog.accounts(id),
    usage_date date NOT NULL,
    requests integer NOT NULL CHECK(requests > 0),
    PRIMARY KEY(account_id,usage_date)
);

CREATE TABLE blog.trial_ai_images (
    id uuid PRIMARY KEY,
    author_id bigint NOT NULL REFERENCES blog.accounts(id),
    question varchar(1000) NOT NULL,
    sha256 char(64) NOT NULL,
    width integer NOT NULL CHECK(width BETWEEN 1 AND 480),
    height integer NOT NULL CHECK(height BETWEEN 1 AND 2048),
    ai_draft_id uuid REFERENCES blog.ai_drafts(id),
    post_id bigint REFERENCES blog.posts(id),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX trial_ai_images_author ON blog.trial_ai_images(author_id);
