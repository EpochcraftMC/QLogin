-- Run with the matching H2 tools on a trusted, stopped copy in a private, empty directory.
-- No filter on offline_users. An unresolved name, lock or alias blocks the entire import.
CALL CSVWRITE('mixauth.csv', '
SELECT u.player_uuid AS "uuid", k.username AS "username", k.login_mode AS "login_mode",
       CASE WHEN EXISTS (SELECT 1 FROM offline_login_blocks b WHERE b.player_uuid = u.player_uuid)
            THEN ''1'' ELSE ''0'' END AS "blocked",
       CASE WHEN EXISTS (SELECT 1 FROM offline_client_aliases a
                         WHERE a.canonical_offline_uuid = u.player_uuid OR a.client_uuid = u.player_uuid)
            THEN ''1'' ELSE ''0'' END AS "aliased",
       u.password_hash AS "password_hash"
FROM offline_users u LEFT JOIN known_players k ON k.player_uuid = u.player_uuid
ORDER BY u.player_uuid');
