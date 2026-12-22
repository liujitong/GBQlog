UPDATE audit_log SET username = 'System' WHERE username IS NULL OR username = '';

UPDATE audit_log SET ip = 'local', ip_location = '本机' WHERE ip IS NULL OR ip = '';
