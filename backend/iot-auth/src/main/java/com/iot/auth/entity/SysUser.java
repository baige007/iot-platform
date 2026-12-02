package com.iot.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 系统用户，对应 sys_user 表。
 *
 * <p>注意两点：
 * <ol>
 *   <li>{@code password} 存的是 SM3(明文 + salt) 的十六进制，不是明文，也不是可逆加密；</li>
 *   <li>本实体<b>不要直接返回给前端</b>，一律转成 VO。password / salt / phone(SM4 密文)
 *       都属于不该出现在响应里的字段。</li>
 * </ol>
 *
 * @author iot-platform
 */
@Data
@TableName("sys_user")
public class SysUser {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String username;

    /** SM3 口令摘要，64 位十六进制 */
    private String password;

    /** 随机盐，16 位十六进制 */
    private String salt;

    private String realName;

    /** 手机号，SM4 密文存储 */
    private String phone;

    private String deptName;

    private String avatar;

    /** 1 启用 0 停用 */
    private Integer status;

    /** 连续登录失败次数 */
    private Integer failCount;

    /** 锁定截止时间，null 表示未锁定 */
    private LocalDateTime lockUntil;

    private LocalDateTime lastLoginAt;

    /** 建表时给了 DEFAULT CURRENT_TIMESTAMP，这里不设自动填充，交给数据库 */
    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    @TableLogic
    private Integer delFlag;
}
