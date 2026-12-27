package cn.lili.modules.distribution.serviceimpl;

import cn.lili.modules.distribution.entity.dos.Distribution;
import cn.lili.modules.distribution.entity.dos.DistributionRecruitApplication;
import cn.lili.modules.distribution.entity.enums.DistributionStatusEnum;
import cn.lili.modules.distribution.mapper.DistributionRecruitApplicationMapper;
import cn.lili.modules.distribution.service.DistributionCustomerRelationService;
import cn.lili.modules.distribution.support.DistributionMemberSupport;
import cn.lili.modules.distribution.support.DistributionParentBindSupport;
import cn.lili.modules.distribution.support.DistributionRecruitPendingTokenSupport;
import cn.lili.modules.distribution.support.DistributionRecruitSettingSupport;
import cn.lili.modules.distribution.support.DistributionSettingSupport;
import cn.lili.modules.goods.service.GoodsService;
import cn.lili.modules.goods.service.GoodsSkuService;
import cn.lili.modules.member.entity.dos.Member;
import cn.lili.modules.member.service.MemberService;
import cn.lili.modules.order.order.service.OrderItemService;
import cn.lili.modules.order.order.service.OrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 分销自动入池待审申请补写招募邀请人及审核兜底消费单元测试。
 *
 * <p>覆盖先下单自动生成 {@code AUTO_ENTRY} 待审申请、后扫码访问招募邀请卡的场景，
 * 确保有效邀请人可回填且不覆盖已有邀请人，审核通过时准确挂接上级分销员。</p>
 *
 * @author Bulbasaur
 * @since 2026-12-24
 */
class DistributionRecruitPendingInviterBackfillTest {

    /** 招募申请数据访问模拟对象 */
    private DistributionRecruitApplicationMapper applicationMapper;

    /** 分销员信息支撑模拟对象 */
    private DistributionMemberSupport memberSupport;

    /** 上级分销员绑定支撑模拟对象 */
    private DistributionParentBindSupport parentBindSupport;

    /** 待生效招募令牌支撑模拟对象 */
    private DistributionRecruitPendingTokenSupport pendingTokenSupport;

    /** 会员服务模拟对象 */
    private MemberService memberService;

    /** 被测分销招募服务 */
    private DistributionRecruitServiceImpl service;

    /**
     * 初始化测试依赖与被测服务。
     */
    @BeforeEach
    void setUp() {
        applicationMapper = mock(DistributionRecruitApplicationMapper.class);
        memberSupport = mock(DistributionMemberSupport.class);
        parentBindSupport = mock(DistributionParentBindSupport.class);
        pendingTokenSupport = mock(DistributionRecruitPendingTokenSupport.class);
        memberService = mock(MemberService.class);

        service = new DistributionRecruitServiceImpl(
                mock(DistributionRecruitSettingSupport.class),
                mock(DistributionSettingSupport.class),
                applicationMapper,
                memberSupport,
                mock(DistributionCustomerRelationService.class),
                parentBindSupport,
                pendingTokenSupport,
                memberService,
                mock(OrderService.class),
                mock(OrderItemService.class),
                mock(GoodsService.class),
                mock(GoodsSkuService.class)
        );
    }

    /**
     * 验证已存在空邀请人的 AUTO_ENTRY 待审申请时，savePendingRecruitToken 会补写有效邀请人。
     */
    @Test
    void savePendingRecruitTokenBackfillsPendingAutoEntryInviter() {
        DistributionRecruitApplication pending = new DistributionRecruitApplication();
        pending.setId("app_1");
        pending.setMemberId("member_b");
        pending.setApplySource("AUTO_ENTRY");
        pending.setApplicationStatus("PENDING");
        when(applicationMapper.selectOne(any())).thenReturn(pending);

        Distribution inviterA = buildActiveDistributor("dist_a", "member_a");
        when(memberSupport.getById("dist_a")).thenReturn(inviterA);

        service.savePendingRecruitToken("member_b", "recruit_dist_a");

        verify(pendingTokenSupport).save("member_b", "recruit_dist_a");
        verify(applicationMapper).updateById(pending);
        assertEquals("recruit_dist_a", pending.getRecruitToken());
        assertEquals("dist_a", pending.getRecruitInviterId());
    }

    /**
     * 验证已有明确邀请人、非自动入池来源或自邀场景均不得覆写待审申请的邀请人字段。
     */
    @Test
    void savePendingRecruitTokenDoesNotOverwriteExistingOrSelfInviter() {
        DistributionRecruitApplication existingInviterApp = new DistributionRecruitApplication();
        existingInviterApp.setId("app_2");
        existingInviterApp.setMemberId("member_b");
        existingInviterApp.setApplySource("AUTO_ENTRY");
        existingInviterApp.setRecruitInviterId("dist_old");
        when(applicationMapper.selectOne(any())).thenReturn(existingInviterApp);

        service.savePendingRecruitToken("member_b", "dist_new");

        verify(applicationMapper, never()).updateById(any(DistributionRecruitApplication.class));
        assertEquals("dist_old", existingInviterApp.getRecruitInviterId());

        DistributionRecruitApplication selfPending = new DistributionRecruitApplication();
        selfPending.setId("app_3");
        selfPending.setMemberId("member_a");
        selfPending.setApplySource("AUTO_ENTRY");
        when(applicationMapper.selectOne(any())).thenReturn(selfPending);
        when(memberSupport.getById("dist_a")).thenReturn(buildActiveDistributor("dist_a", "member_a"));

        service.savePendingRecruitToken("member_a", "dist_a");

        verify(applicationMapper, never()).updateById(any(DistributionRecruitApplication.class));
        assertNull(selfPending.getRecruitInviterId());
    }

    /**
     * 验证审核通过时若申请单缺少邀请人但缓存中存在有效待生效令牌，会兜底解析并绑定上级且清理令牌。
     */
    @Test
    void auditPassConsumesPendingTokenToBindParentWhenApplicationMissingInviter() {
        DistributionRecruitApplication application = new DistributionRecruitApplication();
        application.setId("app_4");
        application.setMemberId("member_b");
        application.setDistributionId("dist_b");
        application.setApplySource("AUTO_ENTRY");
        application.setBoundDistributorId("dist_a");
        when(applicationMapper.selectById("app_4")).thenReturn(application);
        when(pendingTokenSupport.get("member_b")).thenReturn("recruit_dist_a");
        when(memberSupport.getById("dist_a")).thenReturn(buildActiveDistributor("dist_a", "member_a"));

        Member memberB = new Member();
        memberB.setId("member_b");
        memberB.setNickName("用户B");
        when(memberService.getById("member_b")).thenReturn(memberB);

        Distribution activatedB = buildActiveDistributor("dist_b", "member_b");
        when(memberSupport.activateOnRecruitPass("member_b", "用户B")).thenReturn(activatedB);

        service.auditApplication("app_4", true, "审核通过", "admin_1");

        assertEquals("dist_a", application.getRecruitInviterId());
        assertEquals("recruit_dist_a", application.getRecruitToken());
        verify(pendingTokenSupport).clear("member_b");
        verify(parentBindSupport).bindParentOnAuditPass("dist_b", "dist_a", "dist_a");
    }

    /**
     * 构造已通过审核的分销员实体用于测试。
     *
     * @param distributionId 分销员 ID
     * @param memberId       会员 ID
     * @return 审核通过状态的分销员实体
     */
    private Distribution buildActiveDistributor(String distributionId, String memberId) {
        Distribution distribution = new Distribution();
        distribution.setId(distributionId);
        distribution.setMemberId(memberId);
        distribution.setDistributionStatus(DistributionStatusEnum.PASS.name());
        return distribution;
    }
}
