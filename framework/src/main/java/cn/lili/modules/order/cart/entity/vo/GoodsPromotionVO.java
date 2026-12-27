package cn.lili.modules.order.cart.entity.vo;

import cn.lili.common.enums.PromotionTypeEnum;
import cn.lili.modules.promotion.entity.dos.PromotionGoods;
import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.io.Serializable;
import java.util.Date;

/**
 * 商品促销VO
 *
 * @author Chopper
 * @since 2020-04-01 10:42 上午
 */
@Data
@Schema(description = "购物车中")
public class GoodsPromotionVO implements Serializable {


    private static final long serialVersionUID = 1622051257060817414L;
    @JsonFormat(timezone = "GMT+8", pattern = "yyyy-MM-dd HH:mm:ss")
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @Schema(description = "活动开始时间")
    private Date startTime;

    @JsonFormat(timezone = "GMT+8", pattern = "yyyy-MM-dd HH:mm:ss")
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @Schema(description = "活动结束时间")
    private Date endTime;

    @Schema(description = "活动id")
    private String promotionId;

    /**
     * @see PromotionTypeEnum
     */
    @Schema(description = "活动工具类型")
    private String promotionType;

    @Schema(description = "活动名称")
    private String title;


    @Schema(description = "限购数量")
    private Integer limitNum;

    public GoodsPromotionVO(PromotionGoods promotionGoods) {
        this.startTime = promotionGoods.getStartTime();
        this.endTime = promotionGoods.getEndTime();
        this.promotionId = promotionGoods.getPromotionId();
        this.setPromotionType(promotionGoods.getPromotionType());
        this.setLimitNum(promotionGoods.getLimitNum());
    }

    public GoodsPromotionVO() {

    }
}
