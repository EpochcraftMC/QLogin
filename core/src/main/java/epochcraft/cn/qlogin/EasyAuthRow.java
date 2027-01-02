package epochcraft.cn.qlogin;

/** Restrict the EasyAuth v1 JSON envelope in SQLite. Do not fetch IPs, tokens or factor values. */
final class EasyAuthRow {
    private EasyAuthRow() {}

    static String projection() {
        String known = "'password','last_ip','last_authenticated_date','login_tries','last_kicked_date',"
                + "'online_account','registration_date','data_version','forced_uuid','session_timeout',"
                + "'show_login_dialog','otp_secret','otp_enabled','session_token_hash','session_token_expires',"
                + "'passkeys','registered_with_code'";
        String valid = "typeof(data)='text' AND length(CAST(data AS BLOB))<=8192 AND instr(data,char(0))=0"
                + " AND json_valid(data) AND instr(data,'\\u0000')=0";
        String factor = "json_type(data,'$.otp_enabled') IS NOT 'false'"
                + " OR json_extract(data,'$.otp_secret') IS NOT NULL"
                + " OR json_type(data,'$.passkeys') IS NOT 'array' OR json_array_length(data,'$.passkeys')<>0";
        String ambiguous = "json_type(data) IS NOT 'object' OR json_type(data,'$.data_version') IS NOT 'integer'"
                + " OR json_extract(data,'$.data_version') IS NOT 1"
                + " OR json_extract(data,'$.online_account') IS NOT 'FALSE' OR online_account COLLATE BINARY IS NOT 'FALSE'"
                + " OR json_extract(data,'$.forced_uuid') IS NOT NULL OR json_extract(data,'$.registered_with_code') IS NOT NULL"
                + " OR json_extract(data,'$.login_tries') IS NOT 0"
                + " OR EXISTS (SELECT 1 FROM json_each(data) GROUP BY key HAVING count(*)>1 OR key NOT IN (" + known + "))";
        return SqliteSource.text("uuid") + "," + SqliteSource.text("username")
                + ",CASE WHEN " + valid + " THEN " + SqliteSource.text("json_extract(data,'$.password')") + " END"
                + ",CASE WHEN " + valid + " THEN (" + factor + ") ELSE 0 END"
                + ",CASE WHEN " + valid + " THEN (" + ambiguous + ") ELSE 1 END,"
                + SqliteSource.text("username_lower");
    }
}
