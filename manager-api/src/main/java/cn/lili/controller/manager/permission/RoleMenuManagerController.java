package cn.lili.controller.manager.permission;

import cn.lili.common.enums.ResultUtil;
import cn.lili.common.vo.ResultMessage;
import cn.lili.modules.permission.entity.dos.RoleMenu;
import cn.lili.modules.permission.service.RoleMenuService;
import cn.lili.modules.system.aspect.annotation.SystemLogPoint;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;


/**
 * 管理端,角色菜单接口
 *
 * @author Chopper
 * @since 2020/11/22 11:40
 */
@RestController
@Tag(name = "管理端,角色菜单接口")
@RequestMapping("/manager/permission/roleMenu")
@RequiredArgsConstructor
public class RoleMenuManagerController {

    /** 角色菜单关联服务 */
    private final RoleMenuService roleMenuService;

    @Operation(description = "查看某角色拥有到菜单")
    @GetMapping("/{roleId}")
    @Parameter(name = "roleId", description = "角色ID")
    public ResultMessage<List<RoleMenu>> get(@PathVariable String roleId) {
        return ResultUtil.data(roleMenuService.findByRoleId(roleId));
    }

    @SystemLogPoint(description = "配置角色菜单权限", customerLog = "'角色id=' + #roleId + ', 授权菜单数=' + (#roleMenus != null ? #roleMenus.size() : 0)")
    @Operation(description = "保存角色菜单")
    @PostMapping("/{roleId}")
    @Parameter(name = "roleId", description = "角色ID")
    @Parameter(name = "roleMenus", description = "角色菜单列表")
    public ResultMessage save(@PathVariable String roleId, @RequestBody List<RoleMenu> roleMenus) {
        roleMenuService.updateRoleMenu(roleId, roleMenus);
        return ResultUtil.success();
    }

}
