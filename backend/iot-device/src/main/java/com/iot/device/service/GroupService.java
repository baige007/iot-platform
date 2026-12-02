package com.iot.device.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.iot.common.api.ResultCode;
import com.iot.common.exception.BizException;
import com.iot.device.dto.DeviceDto;
import com.iot.device.entity.DevGroup;
import com.iot.device.mapper.DeviceMapper;
import com.iot.device.mapper.GroupMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 设备分组（行业 / 区域）业务逻辑。
 *
 * @author iot-platform
 */
@Service
public class GroupService {

    private static final Logger log = LoggerFactory.getLogger(GroupService.class);

    private final GroupMapper groupMapper;

    private final DeviceMapper deviceMapper;

    public GroupService(GroupMapper groupMapper, DeviceMapper deviceMapper) {
        this.groupMapper = groupMapper;
        this.deviceMapper = deviceMapper;
    }

    /**
     * 分组树。
     *
     * @param groupType 1 行业 / 2 区域；为空返回全部（两种维度混在一棵树里，仅调试用）
     */
    public List<DeviceDto.GroupNode> tree(Integer groupType) {
        List<DevGroup> all = groupMapper.selectList(Wrappers.<DevGroup>lambdaQuery()
                .eq(groupType != null, DevGroup::getGroupType, groupType)
                .orderByAsc(DevGroup::getSortNo)
                .orderByAsc(DevGroup::getId));

        // 每个分组「直接挂的设备数」
        Map<Long, Long> directCount = new HashMap<>();
        for (DeviceMapper.GroupCount gc : deviceMapper.countByGroup()) {
            directCount.put(gc.getGroupId(), gc.getCnt() == null ? 0L : gc.getCnt());
        }

        Map<Long, DeviceDto.GroupNode> nodeMap = new LinkedHashMap<>();
        for (DevGroup g : all) {
            DeviceDto.GroupNode node = new DeviceDto.GroupNode();
            node.setId(g.getId());
            node.setParentId(g.getParentId());
            node.setGroupName(g.getGroupName());
            node.setGroupType(g.getGroupType());
            node.setSortNo(g.getSortNo());
            node.setPath(g.getPath());
            node.setChildren(new ArrayList<>());
            nodeMap.put(g.getId(), node);
        }

        // 「含子分组」的总数：按物化路径前缀累加。
        // 树一般只有几十个节点，这里 O(n²) 完全可接受；节点上千再换成一次遍历累加。
        for (DeviceDto.GroupNode node : nodeMap.values()) {
            long sum = 0;
            for (DevGroup g : all) {
                if (g.getPath() != null && g.getPath().startsWith(node.getPath() == null ? "#" : node.getPath())) {
                    sum += directCount.getOrDefault(g.getId(), 0L);
                }
            }
            node.setDeviceCount(sum);
        }

        List<DeviceDto.GroupNode> roots = new ArrayList<>();
        for (DevGroup g : all) {
            DeviceDto.GroupNode node = nodeMap.get(g.getId());
            DeviceDto.GroupNode parent = g.getParentId() == null ? null : nodeMap.get(g.getParentId());
            if (parent == null) {
                roots.add(node);
            } else {
                parent.getChildren().add(node);
            }
        }
        return roots;
    }

    /**
     * 某分组及其所有子孙分组的 id。
     *
     * <p>列表筛选「点父节点看全部设备」依赖它。
     */
    public List<Long> descendantIds(Long groupId) {
        DevGroup group = groupMapper.selectById(groupId);
        if (group == null || group.getPath() == null) {
            return List.of();
        }
        return groupMapper.selectList(Wrappers.<DevGroup>lambdaQuery()
                        .likeRight(DevGroup::getPath, group.getPath()))
                .stream()
                .map(DevGroup::getId)
                .toList();
    }

    public DevGroup mustExist(Long groupId) {
        DevGroup group = groupMapper.selectById(groupId);
        if (group == null) {
            throw new BizException(ResultCode.PARAM_INVALID, "分组不存在，请重新选择");
        }
        return group;
    }

    public Long create(DeviceDto.GroupSaveRequest request) {
        DevGroup parent = request.getParentId() == null || request.getParentId() == 0
                ? null : mustExist(request.getParentId());

        if (parent != null && !parent.getGroupType().equals(request.getGroupType())) {
            throw new BizException(ResultCode.PARAM_INVALID, "上级分组与本节点不是同一维度（行业/区域）");
        }

        DevGroup group = new DevGroup();
        group.setParentId(parent == null ? 0L : parent.getId());
        group.setGroupName(request.getGroupName().trim());
        group.setGroupType(request.getGroupType());
        group.setSortNo(request.getSortNo() == null ? 0 : request.getSortNo());
        // 先占位插入拿到自增 id，再回填 path：物化路径必须包含自己的 id
        group.setPath("/");
        groupMapper.insert(group);

        String parentPath = parent == null ? "/" : parent.getPath();
        group.setPath(parentPath + group.getId() + "/");
        groupMapper.updateById(group);

        log.info("新增分组 id={} name={} path={}", group.getId(), group.getGroupName(), group.getPath());
        return group.getId();
    }

    public void update(Long id, DeviceDto.GroupSaveRequest request) {
        DevGroup group = mustExist(id);
        DevGroup newParent = request.getParentId() == null || request.getParentId() == 0
                ? null : mustExist(request.getParentId());

        if (newParent != null && newParent.getId().equals(id)) {
            throw new BizException(ResultCode.PARAM_INVALID, "上级分组不能是自己");
        }
        // 移动到自己的子孙下会把树变成环，之后所有按 path 的查询都会失效
        if (newParent != null && newParent.getPath() != null && group.getPath() != null
                && newParent.getPath().startsWith(group.getPath())) {
            throw new BizException(ResultCode.PARAM_INVALID, "不能移动到自己的下级分组里");
        }
        if (newParent != null && !newParent.getGroupType().equals(request.getGroupType())) {
            throw new BizException(ResultCode.PARAM_INVALID, "上级分组与本节点不是同一维度（行业/区域）");
        }

        String oldPath = group.getPath();
        String newPath = (newParent == null ? "/" : newParent.getPath()) + id + "/";

        DevGroup update = new DevGroup();
        update.setId(id);
        update.setParentId(newParent == null ? 0L : newParent.getId());
        update.setGroupName(request.getGroupName().trim());
        update.setGroupType(request.getGroupType());
        update.setSortNo(request.getSortNo() == null ? 0 : request.getSortNo());
        update.setPath(newPath);

        if (!newPath.equals(oldPath)) {
            // 先改子孙再改自己：如果先改自己，子孙的旧前缀就对不上了
            int moved = groupMapper.moveSubtree(oldPath, newPath, id);
            log.info("分组 {} 从 {} 移到 {}，连带调整 {} 个子节点", id, oldPath, newPath, moved);
        }
        groupMapper.updateById(update);
    }

    public void delete(Long id) {
        DevGroup group = mustExist(id);

        Long children = groupMapper.selectCount(Wrappers.<DevGroup>lambdaQuery()
                .eq(DevGroup::getParentId, id));
        if (children != null && children > 0) {
            throw new BizException(ResultCode.DATA_REFERENCED, "该分组下还有子分组，请先删除子分组");
        }

        Long devices = deviceMapper.selectCount(Wrappers.<com.iot.device.entity.DevDevice>lambdaQuery()
                .eq(com.iot.device.entity.DevDevice::getGroupId, id));
        if (devices != null && devices > 0) {
            throw new BizException(ResultCode.DATA_REFERENCED,
                    "该分组下还有 " + devices + " 台设备，请先移走再删除");
        }

        groupMapper.deleteById(id);
        log.info("删除分组 id={} name={} path={}", id, group.getGroupName(), group.getPath());
    }
}
