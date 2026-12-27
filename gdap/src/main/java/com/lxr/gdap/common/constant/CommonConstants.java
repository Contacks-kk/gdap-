package com.lxr.gdap.common.constant;

/**
 * Shared platform constants for date formats, pagination limits, hashing, SQL bounds, and async execution.
 */
public final class CommonConstants {

    public static final String DATE_TIME_PATTERN = "yyyy-MM-dd HH:mm:ss";
    public static final String DATE_PATTERN = "yyyy-MM-dd";
    public static final String COMPACT_TIME_PATTERN = "yyyyMMddHHmmss";

    public static final long DEFAULT_PAGE_NUM = 1L;
    public static final long DEFAULT_PAGE_SIZE = 10L;
    public static final long MAX_PAGE_SIZE = 100L;
    public static final long MYBATIS_MAX_LIMIT = 500L;
    public static final int MAX_LIST_SIZE = 500;
    public static final String LIMIT_ONE_SQL = "LIMIT 1";
    public static final String LIMIT_MAX_LIST_SQL = "LIMIT " + MAX_LIST_SIZE;

    public static final int FLAG_NO = 0;
    public static final int FLAG_YES = 1;
    public static final int STATUS_ENABLED = 1;
    public static final int DELETED_NO = 0;
    public static final int AUDIT_SUCCESS = 1;
    public static final int AUDIT_FAILED = 0;
    public static final int READ_STATUS_UNREAD = 0;
    public static final int READ_STATUS_READ = 1;
    public static final int INITIAL_VERSION_NO = 1;

    public static final String HASH_ALGORITHM_SHA256 = "SHA-256";
    public static final int SHA256_HEX_LENGTH = 64;
    public static final long NANOS_PER_MILLI = 1_000_000L;
    public static final long MILLIS_PER_SECOND = 1_000L;

    public static final int MAX_USER_AGENT_LENGTH = 250;
    public static final int MAX_AUDIT_ERROR_LENGTH = 480;
    public static final String UNKNOWN_CLIENT_IP = "unknown";

    public static final String CONTRACT_NO_PREFIX = "LC-";
    public static final String BATCH_NO_PREFIX = "BATCH-";
    public static final String AMENDMENT_NO_PREFIX = "AMD-";
    public static final String TASK_NO_PREFIX = "TASK-";
    public static final String EVIDENCE_ID_PREFIX = "EVD-";
    public static final String TEMPLATE_EVIDENCE_PREFIX = "TEVD-";
    public static final int RANDOM_SUFFIX_LEN_SHORT = 6;
    public static final int RANDOM_SUFFIX_LEN_EVIDENCE = 16;
    public static final int INVITE_TOKEN_LENGTH = 32;

    public static final String FISCO_RECEIPT_SUCCESS_STATUS = "0x0";
    public static final String HEX_PREFIX_LOWER = "0x";
    public static final String HEX_PREFIX_UPPER = "0X";
    public static final int HEX_RADIX = 16;

    public static final String HEALTH_STATUS_UP = "UP";
    public static final String SERVICE_NAME = "gdap";

    public static final int HTTP_CODE_SUCCESS = 200;
    public static final int HTTP_CODE_INTERNAL_ERROR = 500;
    public static final int DOMAIN_CLIENT_ERROR_MIN = 4000;
    public static final int DOMAIN_CLIENT_ERROR_MAX = 5000;
    public static final int DOMAIN_SERVER_ERROR_MAX = 6000;

    public static final int PDF_SUMMARY_MAX_LENGTH = 160;
    public static final int PDF_DEFAULT_STAMP_PAGE = 1;
    public static final float PDF_DEFAULT_STAMP_X = 340F;
    public static final String PDF_FONT_DISABLED_NONE = "NONE";
    public static final String PDF_FONT_DISABLED_VALUE = "DISABLED";

    public static final String ASYNC_EXECUTOR_NAME = "gdapAsyncExecutor";
    public static final int ASYNC_CORE_POOL_SIZE = 4;
    public static final int ASYNC_MAX_POOL_SIZE = 8;
    public static final int ASYNC_QUEUE_CAPACITY = 200;
    public static final int ASYNC_KEEP_ALIVE_SECONDS = 60;
    public static final int ASYNC_AWAIT_TERMINATION_SECONDS = 30;
    public static final String ASYNC_THREAD_NAME_PREFIX = "gdap-async-";

    /**
     * Prevent instantiation of constants utility class.
     */
    private CommonConstants() {
    }
}
