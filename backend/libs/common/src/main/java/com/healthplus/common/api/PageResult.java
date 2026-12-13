package com.healthplus.common.api;

import java.util.List;

/** Paging payload used by list endpoints (admin tables, mobile lists). */
public record PageResult<T>(List<T> items, long total, int page, int size) {
}
