package com.alibaba.qlexpress4.test.constructor;

import java.util.Collections;
import java.util.List;

public class ListResult<T> {
    public final List<T> contents;

    public ListResult(T value) {
        contents = Collections.singletonList(value);
    }

    public ListResult(List<T> values) {
        contents = values;
    }
}
