package cn.lili.controller.manager.permission;

import cn.lili.common.enums.ResultUtil;
import cn.lili.common.vo.ResultMessage;
import cn.lili.modules.permission.entity.dos.UserRole;
import cn.lili.modules.permission.service.UserRoleService;
import cn.lili.modules.system.aspect.annotation.SystemLogPoint;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;


/**
 * 管理端,管理员角色接口
 *
 * @author Chopper
 * @since 2020/11/22 11:53
 */
@RestController
@Tag(name = "管理端,管理员角色接口")
@RequestMapping("/manager/permission/userRole")
@RequiredArgsConstructor
public class UserRoleManagerController {

    /** 管理员角色关联服务 */
    private final UserRoleService userRoleService;

    @Operation(description = "查看管理员角色")
    @Parameter(name = "userId", description = "管理员ID", required = true)
    @GetMapping("/{userId}")
    public ResultMessage<UserRole> get(@PathVariable String userId) {
        UserRole userRole = userRoleService.getById(userId);
        return ResultUtil.data(userRole);
    }

    @SystemLogPoint(description = "更新管理员角色关联", customerLog = "'管理员id=' + #userId + ', 角色数=' + (#userRole != null ? #userRole.size() : 0)")
    @Operation(description = "更新角色菜单")
    @Parameter(name = "userId", description = "管理员ID", required = true)
    @PutMapping("/{userId}")
    public ResultMessage<UserRole> update(@PathVariable String userId, List<UserRole> userRole) {
        userRoleService.updateUserRole(userId, userRole);
        return ResultUtil.success();
    }

}
