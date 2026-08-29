package com.hmdp.service.impl;

import com.hmdp.dto.Result;
import com.hmdp.entity.BlogComments;
import com.hmdp.mapper.BlogCommentsMapper;
import com.hmdp.service.IBlogCommentsService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.service.IBlogService;
import com.hmdp.utils.UserHolder;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class BlogCommentsServiceImpl extends ServiceImpl<BlogCommentsMapper, BlogComments> implements IBlogCommentsService {

    @Resource
    private IBlogService blogService;

    @Override
    public Result saveBlogComments(BlogComments blogComments) {
        // 1.获取登录用户
        Long userId = UserHolder.getUser().getId();
        blogComments.setUserId(userId);
        // 2.保存评论
        boolean success = save(blogComments);
        if (!success) {
            return Result.fail("保存评论失败！");
        }
        // 3.笔记的评论数量+1
        blogService.update()
                .setSql("comments = comments + 1").eq("id", blogComments.getBlogId()).update();
        return Result.ok();
    }
}
