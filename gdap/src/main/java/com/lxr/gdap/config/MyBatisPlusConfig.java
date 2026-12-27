package com.lxr.gdap.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.lxr.gdap.common.constant.CommonConstants;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus configuration configured for PostgreSQL pagination.
 */
@Configuration
public class MyBatisPlusConfig {

    /**
     * Register MyBatis-Plus interceptor with PostgreSQL pagination dialect.
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();

        // Bind pagination plugin explicitly to PostgreSQL dialect
        PaginationInnerInterceptor paginationInterceptor = new PaginationInnerInterceptor(DbType.POSTGRE_SQL);
        paginationInterceptor.setMaxLimit(CommonConstants.MYBATIS_MAX_LIMIT);
        interceptor.addInnerInterceptor(paginationInterceptor);
        return interceptor;
    }
}
