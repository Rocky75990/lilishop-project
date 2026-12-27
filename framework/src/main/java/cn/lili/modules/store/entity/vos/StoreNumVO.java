package cn.lili.modules.store.entity.vos;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 店铺各状态数量统计 VO。
 * 用于管理端店铺列表顶部状态页签展示对应数量，其中 allNum 与列表默认“全部”查询口径（OPEN + CLOSED）保持一致。
 *
 * @author Bulbasaur
 * @since 2026-12-22
 */
@Data
public class StoreNumVO {

    @Schema(description = "全部页签店铺数量，对应开启中（OPEN）与已关闭（CLOSED）状态合计")
    private Integer allNum = 0;

    @Schema(description = "开启中店铺数量，对应状态 OPEN")
    private Integer openNum = 0;

    @Schema(description = "已关闭店铺数量，对应状态 CLOSED")
    private Integer closedNum = 0;

    @Schema(description = "审核中店铺数量，对应状态 APPLYING")
    private Integer applyingNum = 0;

    @Schema(description = "审核拒绝店铺数量，对应状态 REFUSED")
    private Integer refusedNum = 0;
}
