package com.devflow.blog.service;

public interface AiImageClient {
    // Returned bytes must be a decoded raster file, not a URL to fetch.
    byte[] generate(String question,String model);
}
