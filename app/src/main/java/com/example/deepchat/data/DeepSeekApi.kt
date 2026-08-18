package com.example.deepchat.data

import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Streaming

/**
 * DeepSeek 开放平台的接口声明。
 * Retrofit 的玩法：你只声明"接口长什么样"，真正发请求的代码由它替你生成。
 */
interface DeepSeekApi {

    /**
     * @Streaming：告诉 Retrofit 别把整个响应读完再返回，
     * 我要边收边读——没有它就没有"打字机"效果，只有"憋很久然后一次性弹出"。
     */
    @Streaming
    @POST("chat/completions")
    suspend fun chatCompletions(
        @Body body: ChatRequest,
        @Header("Authorization") authorization: String,
    ): ResponseBody
}
