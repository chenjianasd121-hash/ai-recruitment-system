package com.example.aimatch.common;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.util.List;

public record PageData<T>(List<T> records, long total, int pageNum, int pageSize, long pages) {
    public static <T> PageData<T> of(Page<T> page) {
        return new PageData<>(page.getRecords(), page.getTotal(), (int) page.getCurrent(), (int) page.getSize(), page.getPages());
    }

    public static <T> PageData<T> fromList(List<T> all, int pageNum, int pageSize) {
        int from = Math.max(0, (pageNum - 1) * pageSize);
        int to = Math.min(all.size(), from + pageSize);
        List<T> records = from >= all.size() ? List.of() : all.subList(from, to);
        int pages = (int) Math.ceil(all.size() * 1.0 / pageSize);
        return new PageData<>(records, all.size(), pageNum, pageSize, pages);
    }
}
