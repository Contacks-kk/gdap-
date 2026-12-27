package com.lxr.gdap.common.api;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.Data;

import java.util.Collections;
import java.util.List;

/**
 * Unified pagination response payload.
 */
@Data
public class PageResult<T> {

    private long pageNum;
    private long pageSize;
    private long total;
    private List<T> records;

    /**
     * Convert a MyBatis-Plus Page object into a PageResult.
     */
    public static <T> PageResult<T> of(Page<T> page) {
        PageResult<T> result = new PageResult<>();
        result.setPageNum(page.getCurrent());
        result.setPageSize(page.getSize());
        result.setTotal(page.getTotal());
        result.setRecords(page.getRecords() != null ? page.getRecords() : Collections.emptyList());
        return result;
    }

    /**
     * Construct a PageResult from explicit pagination metadata and items.
     */
    public static <T> PageResult<T> of(long pageNum, long pageSize, long total, List<T> records) {
        PageResult<T> result = new PageResult<>();
        result.setPageNum(pageNum);
        result.setPageSize(pageSize);
        result.setTotal(total);
        result.setRecords(records != null ? records : Collections.emptyList());
        return result;
    }
}
