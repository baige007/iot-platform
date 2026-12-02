package com.iot.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.iot.auth.entity.SysUser;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 用户数据访问。
 *
 * <p>只用 MyBatis-Plus 的 {@link BaseMapper} + 注解 SQL，不写 XML。
 * 理由：登录链路只有 3 条查询，XML 反而增加维护成本；
 * 后续设备、告警那些多表联查再考虑 XML 或 QueryWrapper。
 *
 * @author iot-platform
 */
@Mapper
public interface SysUserMapper extends BaseMapper<SysUser> {

    /**
     * 查询用户拥有的角色编码与权限码。
     *
     * <p>一张表就够：权限码是 sys_role.permissions 里的 JSON 数组，
     * 取回来后由 Service 解析并拍平，避免 SQL 里做 JSON 展开。
     *
     * @param userId 用户主键
     * @return 每行一个角色，permissions 是 JSON 字符串
     */
    @Select("""
            SELECT r.role_code   AS roleCode,
                   r.permissions AS permissions
              FROM sys_role r
              JOIN sys_user_role ur ON ur.role_id = r.id
             WHERE ur.user_id = #{userId}
            """)
    List<RolePermission> selectRolePermissions(@Param("userId") Long userId);

    /**
     * 角色权限投影。
     */
    class RolePermission {
        private String roleCode;
        private String permissions;

        public String getRoleCode() {
            return roleCode;
        }

        public void setRoleCode(String roleCode) {
            this.roleCode = roleCode;
        }

        public String getPermissions() {
            return permissions;
        }

        public void setPermissions(String permissions) {
            this.permissions = permissions;
        }
    }
}
