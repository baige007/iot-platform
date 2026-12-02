package com.iot.common.api;

import java.io.Serializable;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

/**
 * 分页结果包装。
 *
 * <p>设备管理列表、设备地图右侧设备列表、告警记录列表都需要分页，
 * 统一用本结构，前端表格组件可以直接绑定。
 *
 * <p>不直接暴露 MyBatis-Plus 的 {@code IPage}，原因有两个：
 * <ol>
 *   <li>{@code IPage} 序列化后会带 {@code pages}、{@code optimizeCountSql} 等内部字段，
 *       前端拿到一堆无用属性，也不利于以后换 ORM；</li>
 *   <li>common 模块不该依赖持久层框架，网关引用 common 时不应该被拖入 JDBC。</li>
 * </ol>
 *
 * @param <T> 行数据类型
 * @author iot-platform
 */
public class PageResult<T> implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 总记录数 */
    private long total;

    /** 当前页码，从 1 开始 */
    private long page;

    /** 每页条数 */
    private long size;

    /** 当前页数据 */
    private List<T> records;

    public PageResult() {
    }

    public PageResult(long total, long page, long size, List<T> records) {
        this.total = total;
        this.page = page;
        this.size = size;
        this.records = records == null ? Collections.emptyList() : records;
    }

    /**
     * 构造分页结果。
     *
     * @param total   总记录数
     * @param page    当前页，从 1 开始
     * @param size    每页条数
     * @param records 当前页数据
     * @return 分页结果
     */
    public static <T> PageResult<T> of(long total, long page, long size, List<T> records) {
        return new PageResult<>(total, page, size, records);
    }

    /**
     * 空分页结果，用于查询无数据的短路返回。
     *
     * @param page 当前页
     * @param size 每页条数
     * @return 空分页结果
     */
    public static <T> PageResult<T> empty(long page, long size) {
        return new PageResult<>(0L, page, size, Collections.emptyList());
    }

    /**
     * 行数据转换：把实体列表映射为 VO 列表，避免前端拿到多余字段（尤其是密文字段）。
     *
     * @param mapper 实体到 VO 的转换函数
     * @return 新的分页结果
     */
    public <R> PageResult<R> map(Function<T, R> mapper) {
        List<R> mapped = this.records.stream().map(mapper).toList();
        return new PageResult<>(this.total, this.page, this.size, mapped);
    }

    /**
     * 总页数。
     */
    public long getPages() {
        if (size <= 0) {
            return 0;
        }
        return (total + size - 1) / size;
    }

    /* ---------------- getter / setter ---------------- */

    public long getTotal() {
        return total;
    }

    public void setTotal(long total) {
        this.total = total;
    }

    public long getPage() {
        return page;
    }

    public void setPage(long page) {
        this.page = page;
    }

    public long getSize() {
        return size;
    }

    public void setSize(long size) {
        this.size = size;
    }

    public List<T> getRecords() {
        return records;
    }

    public void setRecords(List<T> records) {
        this.records = records;
    }
}
