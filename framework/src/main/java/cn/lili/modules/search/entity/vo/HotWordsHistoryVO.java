package cn.lili.modules.search.entity.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.util.Date;

/**
 * 在线客户
 *
 * @author Chopper
 * @since 2021-02-21 09:59
 */
@Data
public class HotWordsHistoryVO {

    @JsonFormat(timezone = "GMT+8", pattern = "yyyy-MM-dd HH:mm:ss")
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createTime;

    /**
     * 词
     */
    private String keywords;

    /**
     * 分数
     */
    private Integer score;

}
