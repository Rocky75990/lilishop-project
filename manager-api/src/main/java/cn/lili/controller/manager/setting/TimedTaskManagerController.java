package cn.lili.controller.manager.setting;

import cn.lili.common.enums.ResultUtil;
import cn.lili.common.vo.ResultMessage;
import cn.lili.modules.system.aspect.annotation.SystemLogPoint;
import cn.lili.timetask.dto.TimedTaskUpdateDTO;
import cn.lili.timetask.dynamic.DynamicTaskManager;
import cn.lili.timetask.vo.TimedTaskVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 管理端,定时任务管理接口
 */
@Slf4j
@RestController
@Tag(name = "管理端,定时任务管理接口")
@RequestMapping("/manager/setting/timed-task")
@RequiredArgsConstructor
public class TimedTaskManagerController {

    /** 动态定时任务管理器 */
    private final DynamicTaskManager dynamicTaskManager;

    @Operation(summary = "获取定时任务列表")
    @GetMapping
    public ResultMessage<List<TimedTaskVO>> list() {
        return ResultUtil.data(dynamicTaskManager.getTaskList());
    }

    @SystemLogPoint(description = "修改定时任务配置", customerLog = "'任务id=' + (#dto?.id ?: '') + ', cron=' + (#dto?.cron ?: '') + ', status=' + (#dto?.status ?: '')")
    @Operation(summary = "修改定时任务配置（Cron表达式、启用/暂停状态）")
    @PutMapping
    public ResultMessage<Object> update(@Validated @RequestBody TimedTaskUpdateDTO dto) {
        log.info("修改定时任务: {}", dto);
        dynamicTaskManager.updateTask(dto);
        return ResultUtil.success();
    }

    @SystemLogPoint(description = "手动触发定时任务", customerLog = "'手动触发任务id=' + #taskId")
    @Operation(summary = "手动触发指定任务")
    @PostMapping("/trigger/{taskId}")
    public ResultMessage<Object> trigger(@PathVariable String taskId) {
        log.info("手动触发任务: {}", taskId);
        dynamicTaskManager.triggerTask(taskId);
        return ResultUtil.success();
    }
}
