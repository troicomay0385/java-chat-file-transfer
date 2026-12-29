package common;

public final class Protocol {
    public static final int DEFAULT_PORT = 5000;
    public static final int FILE_CHUNK_SIZE = 8192;

    // Client -> Server
    public static final String CMD_LOGIN = "LOGIN";
    public static final String CMD_REGISTER = "REGISTER";
    public static final String CMD_USERS = "USERS";
    public static final String CMD_MSG_ALL = "MSG_ALL";
    public static final String CMD_MSG_PM = "MSG_PM";
    public static final String CMD_TYPING = "TYPING";
    public static final String CMD_HISTORY = "HISTORY";
    public static final String CMD_FILE_OFFER = "FILE_OFFER";
    public static final String CMD_FILE_ACCEPT = "FILE_ACCEPT";
    public static final String CMD_FILE_REJECT = "FILE_REJECT";
    public static final String CMD_QUIT = "QUIT";

    // Server -> Client
    public static final String RESP_OK = "OK";
    public static final String RESP_ERR = "ERR";
    public static final String RESP_USERS = "USERS";
    public static final String RESP_MSG_ALL = "MSG_ALL";
    public static final String RESP_MSG_PM = "MSG_PM";
    public static final String RESP_TYPING = "TYPING";
    public static final String RESP_HIST = "HIST";
    public static final String RESP_HIST_END = "HIST_END";
    public static final String RESP_FILE_OFFER = "FILE_OFFER";
    public static final String RESP_FILE_ACCEPT = "FILE_ACCEPT";
    public static final String RESP_FILE_REJECT = "FILE_REJECT";
    public static final String RESP_USER_JOIN = "USER_JOIN";
    public static final String RESP_USER_LEAVE = "USER_LEAVE";

    // Error codes
    public static final String ERR_USER_EXISTS = "USER_EXISTS";
    public static final String ERR_BAD_NAME = "BAD_NAME";
    public static final String ERR_BAD_PASS = "BAD_PASS";

    private Protocol() {
    }

    public static String sanitizeSingleLine(String text) {
        if (text == null) {
            return "";
        }
        return text.replace('\r', ' ').replace('\n', ' ');
    }
}

