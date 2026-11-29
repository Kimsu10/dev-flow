package com.devflow.blog.mapper;

import org.apache.ibatis.annotations.*;

@Mapper
public interface TrialImageMapper {
    record Image(String id,long authorId,String question,String sha256,int width,int height,String aiDraftId,Long postId) {}
    String COLUMNS="CAST(id AS text) AS id,author_id,question,sha256,width,height,CAST(ai_draft_id AS text) AS ai_draft_id,post_id";
    @Select("SELECT COALESCE((SELECT requests FROM blog.trial_ai_image_usage WHERE account_id=#{accountId} AND usage_date=(CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul')::date),0)")
    int used(long accountId);
    @Select(value="""
        INSERT INTO blog.trial_ai_image_usage(account_id,usage_date,requests)
        VALUES(#{accountId},(CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul')::date,1)
        ON CONFLICT(account_id,usage_date) DO UPDATE SET requests=blog.trial_ai_image_usage.requests+1
        WHERE blog.trial_ai_image_usage.requests < #{limit}
        RETURNING requests
        """,affectData=true)
    @Options(flushCache=Options.FlushCachePolicy.TRUE,useCache=false)
    Integer consume(@Param("accountId") long accountId,@Param("limit") int limit);
    @Insert("INSERT INTO blog.trial_ai_images(id,author_id,question,sha256,width,height) VALUES(CAST(#{id} AS uuid),#{authorId},#{question},#{sha256},#{width},#{height})")
    void insert(Image image);
    @Select("SELECT "+COLUMNS+" FROM blog.trial_ai_images WHERE id=CAST(#{id} AS uuid) AND author_id=#{authorId}")
    Image find(@Param("id") String id,@Param("authorId") long authorId);
    @Select("SELECT "+COLUMNS+" FROM blog.trial_ai_images WHERE id=CAST(#{id} AS uuid) AND author_id=#{authorId} FOR UPDATE")
    Image lock(@Param("id") String id,@Param("authorId") long authorId);
    @Update("UPDATE blog.trial_ai_images SET ai_draft_id=CAST(#{draftId} AS uuid) WHERE id=CAST(#{id} AS uuid) AND author_id=#{authorId} AND ai_draft_id IS NULL")
    void cacheDraft(@Param("id") String id,@Param("authorId") long authorId,@Param("draftId") String draftId);
    @Update("UPDATE blog.trial_ai_images SET post_id=#{postId} WHERE id=CAST(#{id} AS uuid)")
    void published(@Param("id") String id,@Param("postId") long postId);
}
