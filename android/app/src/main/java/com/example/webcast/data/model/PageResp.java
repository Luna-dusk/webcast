package com.example.webcast.data.model;

import java.util.List;

public class PageResp<T> {
    public List<T> list;
    public long total;
    public int page;
    public int size;
}
