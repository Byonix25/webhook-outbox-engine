INSERT INTO webhook_endpoints (
    id,
    endpoint_key,
    name,
    target_url,
    signing_secret,
    rate_limit_per_second,
    max_attempts,
    active
) VALUES (
    '00000000-0000-0000-0000-000000000001',
    'default',
    'Default Chaos Mock Receiver',
    '${default_target_url}',
    '${default_endpoint_signing_secret}',
    10,
    5,
    TRUE
) ON CONFLICT (endpoint_key) DO NOTHING;
