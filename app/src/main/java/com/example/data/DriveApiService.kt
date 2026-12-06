package com.example.data

import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

interface DriveApiService {

    @GET("drive/v3/about?fields=storageQuota,user")
    suspend fun getAbout(
        @Header("Authorization") bearerToken: String
    ): Response<DriveAboutResponse>

    @GET("drive/v3/files")
    suspend fun listFiles(
        @Header("Authorization") bearerToken: String,
        @Query("q") query: String,
        @Query("orderBy") orderBy: String = "createdTime desc",
        @Query("pageSize") pageSize: Int = 100,
        @Query("fields") fields: String = "nextPageToken,files(id,name,mimeType,thumbnailLink,webContentLink,createdTime,size,parents,md5Checksum)",
        @Query("pageToken") pageToken: String? = null
    ): Response<DriveFileListResponse>

    @POST("drive/v3/files?fields=id,name")
    suspend fun createFolder(
        @Header("Authorization") bearerToken: String,
        @Body body: CreateFolderRequest
    ): Response<DriveFileDto>

    @Multipart
    @POST("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name,mimeType,thumbnailLink,webContentLink,createdTime,size,parents,md5Checksum")
    suspend fun uploadPhotoMultipart(
        @Header("Authorization") bearerToken: String,
        @Part("metadata") metadata: RequestBody,
        @Part file: MultipartBody.Part
    ): Response<DriveFileDto>

    @DELETE("drive/v3/files/{fileId}")
    suspend fun deleteFile(
        @Header("Authorization") bearerToken: String,
        @Path("fileId") fileId: String
    ): Response<Unit>

    @Streaming
    @GET("drive/v3/files/{fileId}?alt=media")
    suspend fun downloadFileMedia(
        @Header("Authorization") bearerToken: String,
        @Path("fileId") fileId: String
    ): Response<ResponseBody>
}
