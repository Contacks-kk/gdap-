package com.lxr.gdap.common.util;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxr.gdap.common.constant.CommonConstants;

/**
 * Utility for normalizing pagination parameters and enforcing upper page size bounds.
 */
public final class PageParamUtils {

    /**
     * Prevent instantiation of utility class.
     */
    private PageParamUtils() {
    }

    /**
     * Clamp page number to a minimum of 1.
     */
    public static long normalizePageNum(long pageNum) {
        return Math.max(CommonConstants.DEFAULT_PAGE_NUM, pageNum);
    }

    /**
     * Clamp page size into [1, MAX_PAGE_SIZE] with default fallback for non-positive inputs.
     */
    public static long normalizePageSize(long pageSize) {
        if (pageSize <= 0L) {
            return CommonConstants.DEFAULT_PAGE_SIZE;
        }
        return Math.min(pageSize, CommonConstants.MAX_PAGE_SIZE);
    }

    /**
     * Build a bounded MyBatis-Plus Page object from user-supplied pagination parameters.
     */
    public static <T> Page<T> buildPage(long pageNum, long pageSize) {
        return new Page<>(normalizePageNum(pageNum), normalizePageSize(pageSize));
    }
}
