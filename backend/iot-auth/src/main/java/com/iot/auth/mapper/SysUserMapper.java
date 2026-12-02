package com.iot.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.iot.auth.entity.SysUser;
import org.apache.ibatis.annotations.Insert;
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
     * 按账号查重，<b>包含已逻辑删除的记录</b>。
     *
     * <p>不能用 {@code BaseMapper.selectOne} 代替：{@code @TableLogic} 会自动追加
     * {@code del_flag = 0}，于是「删过的账号再注册」能通过 Java 校验，
     * 却在 INSERT 时撞上 {@code uk_username} 唯一索引，抛出一个前端看不懂的
     * 500。唯一索引不认软删除，查重口径必须和它对齐。
     */
    @Select("SELECT COUNT(*) FROM sys_user WHERE username = #{username}")
    int countByUsernameAny(@Param("username") String username);

    /**
     * 按编码取角色。
     *
     * <p>查库而不是硬编码 {@code role_id = 2}：种子数据的 id 只是当前快照，
     * 换一份初始化脚本就会错位。用编码做业务标识，id 只当数据库内部主键。
     */
    @Select("""
            SELECT id, role_name AS roleName, permissions
              FROM sys_role
             WHERE role_code = #{roleCode}
             LIMIT 1
            """)
    RoleRow selectRoleByCode(@Param("roleCode") String roleCode);

    /** 写用户-角色关联；与 insert 用户放在同一个事务里 */
    @Insert("INSERT INTO sys_user_role (user_id, role_id) VALUES (#{userId}, #{roleId})")
    int insertUserRole(@Param("userId") Long userId, @Param("roleId") Long roleId);

    /**
     * 用户列表（含角色编码）。
     *
     * <p>一条 SQL 把角色聚合出来，不做「先查用户再逐条查角色」的 N+1。
     * 只查 {@code del_flag = 0}，且不 select password / salt / phone。
     */
    @Select("""
            SELECT u.id,
                   u.username,
                   u.real_name     AS realName,
                   u.dept_name     AS deptName,
                   u.status,
                   u.last_login_at AS lastLoginAt,
                   u.create_time   AS createTime,
                   GROUP_CONCAT(r.role_code ORDER BY r.id SEPARATOR ',') AS roleCodes
              FROM sys_user u
              LEFT JOIN sys_user_role ur ON ur.user_id = u.id
              LEFT JOIN sys_role r       ON r.id = ur.role_id
             WHERE u.del_flag = 0
             GROUP BY u.id, u.username, u.real_name, u.dept_name, u.status,
                      u.last_login_at, u.create_time
             ORDER BY u.id
            """)
    List<UserRow> selectUserList();

    /** 角色投影：新增用户时用于回显角色名与权限码 */
    class RoleRow {
        private Long id;
        private String roleName;
        private String permissions;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getRoleName() { return roleName; }
        public void setRoleName(String roleName) { this.roleName = roleName; }
        public String getPermissions() { return permissions; }
        public void setPermissions(String permissions) { this.permissions = permissions; }
    }

    /** 用户列表投影，roleCodes 为逗号分隔，由 Service 拆成列表 */
    class UserRow {
        private Long id;
        private String username;
        private String realName;
        private String deptName;
        private Integer status;
        private java.time.LocalDateTime lastLoginAt;
        private java.time.LocalDateTime createTime;
        private String roleCodes;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getRealName() { return realName; }
        public void setRealName(String realName) { this.realName = realName; }
        public String getDeptName() { return deptName; }
        public void setDeptName(String deptName) { this.deptName = deptName; }
        public Integer getStatus() { return status; }
        public void setStatus(Integer status) { this.status = status; }
        public java.time.LocalDateTime getLastLoginAt() { return lastLoginAt; }
        public void setLastLoginAt(java.time.LocalDateTime lastLoginAt) { this.lastLoginAt = lastLoginAt; }
        public java.time.LocalDateTime getCreateTime() { return createTime; }
        public void setCreateTime(java.time.LocalDateTime createTime) { this.createTime = createTime; }
        public String getRoleCodes() { return roleCodes; }
        public void setRoleCodes(String roleCodes) { this.roleCodes = roleCodes; }
    }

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
