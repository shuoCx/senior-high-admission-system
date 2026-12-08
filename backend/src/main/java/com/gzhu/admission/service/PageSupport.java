package com.gzhu.admission.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

/** 分页参数归一化：页码最小 1，size 默认 20、上限 200。 */
public final class PageSupport {

    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 200;

    private PageSupport() {
    }

    public static <T> Page<T> of(Integer page, Integer size) {
        int current = page == null || page < 1 ? 1 : page;
        int pageSize = size == null || size < 1 ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
        return new Page<>(current, pageSize);
    }
}
