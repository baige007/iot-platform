package com.iot.device.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.iot.device.entity.DevGroup;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 设备分组数据访问。
 *
 * @author iot-platform
 */
@Mapper
public interface GroupMapper extends BaseMapper<DevGroup> {

    /**
     * 统计某个分组（含子分组）下的设备数。
     *
     * <p>用物化路径做前缀匹配，一条 SQL 拿到整棵子树的设备数，
     * 不必在 Java 里递归拼 id 列表。
     *
     * @param pathPrefix 形如 {@code /2/}
     */
    @Select("""
            SELECT COUNT(*)
              FROM dev_device d
              JOIN dev_group g ON g.id = d.group_id AND g.del_flag = 0
             WHERE d.del_flag = 0 AND g.path LIKE CONCAT(#{pathPrefix}, '%')
            """)
    long countDevicesUnderPath(@Param("pathPrefix") String pathPrefix);

    /**
     * 移动子树：把某个节点下所有子孙的 path 前缀从旧值换成新值。
     *
     * <p>物化路径的代价就在这里：移动一次节点要批量改子孙路径。
     * 好在分组树层级浅、移动极少，一条 UPDATE 就够；
     * 若层级深且频繁移动，应改用 closure table。
     *
     * @param oldPath 旧前缀，如 {@code /2/}
     * @param newPath 新前缀，如 {@code /5/2/}
     * @param selfId  自身 id，自身路径单独更新，避免被重复拼接
     */
    @Update("""
            UPDATE dev_group
               SET path = CONCAT(#{newPath}, SUBSTRING(path, CHAR_LENGTH(#{oldPath}) + 1))
             WHERE path LIKE CONCAT(#{oldPath}, '%')
               AND id <> #{selfId}
               AND del_flag = 0
            """)
    int moveSubtree(@Param("oldPath") String oldPath,
                    @Param("newPath") String newPath,
                    @Param("selfId") Long selfId);
}
