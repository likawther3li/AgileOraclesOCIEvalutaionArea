package com.agileoracles.leaveportal.service;

import com.oracle.bmc.auth.ConfigFileAuthenticationDetailsProvider;
import com.oracle.bmc.objectstorage.ObjectStorageClient;
import com.oracle.bmc.objectstorage.requests.GetObjectRequest;
import com.oracle.bmc.objectstorage.requests.ListObjectsRequest;
import com.oracle.bmc.objectstorage.requests.PutObjectRequest;
import com.oracle.bmc.objectstorage.responses.GetObjectResponse;
import com.oracle.bmc.objectstorage.responses.ListObjectsResponse;
import com.oracle.bmc.objectstorage.responses.PutObjectResponse;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.util.List;
import java.util.UUID;

@Service
public class OciStorageService {

    @Value("${oci.region}")
    private String region;

    @Value("${oci.namespace}")
    private String namespace;

    @Value("${oci.bucket-name}")
    private String bucketName;

    @Value("${oci.config-file}")
    private String configFile;

    @Value("${oci.profile:DEFAULT}")
    private String profile;

    private ObjectStorageClient client;

    public record UploadResult(String objectName, String objectId) {
    }

    @PostConstruct
    public void init() throws Exception {
        ConfigFileAuthenticationDetailsProvider provider =
                new ConfigFileAuthenticationDetailsProvider(configFile, profile);
        client = ObjectStorageClient.builder().region(region).build(provider);
    }

    @PreDestroy
    public void shutdown() {
        if (client != null) {
            client.close();
        }
    }

    /**
     * Uploads the given file content to the configured OCI Object Storage bucket.
     * Object names are prefixed with the uploading user's identity plus a short
     * random id, so uploads are traceable to their owner and collisions between
     * uploads of the same original file name are avoided.
     */
    public UploadResult upload(String username, String originalFileName, InputStream content, long contentLength, String contentType) {
        String sanitizedUser = username.replaceAll("[^a-zA-Z0-9]", "-");
        String shortId = UUID.randomUUID().toString().substring(0, 8);
        String objectName = sanitizedUser + "-" + shortId + "-" + originalFileName;

        PutObjectRequest request = PutObjectRequest.builder()
                .namespaceName(namespace)
                .bucketName(bucketName)
                .objectName(objectName)
                .contentLength(contentLength)
                .contentType(contentType)
                .putObjectBody(content)
                .build();

        PutObjectResponse response = client.putObject(request);

        // OCI doesn't return a separate numeric "object id" the way some other
        // object stores do; the ETag + object name uniquely identify the object.
        String objectId = response.getETag() != null ? response.getETag() : objectName;

        return new UploadResult(objectName, objectId);
    }

    /**
     * Lists the names of all objects currently in the configured bucket.
     */
    public List<String> listObjectNames() {
        ListObjectsRequest request = ListObjectsRequest.builder()
                .namespaceName(namespace)
                .bucketName(bucketName)
                .build();

        ListObjectsResponse response = client.listObjects(request);

        return response.getListObjects().getObjects().stream()
                .map(com.oracle.bmc.objectstorage.model.ObjectSummary::getName)
                .toList();
    }

    /**
     * Streams a single object's bytes back from the bucket.
     */
    public GetObjectResponse download(String objectName) {
        GetObjectRequest request = GetObjectRequest.builder()
                .namespaceName(namespace)
                .bucketName(bucketName)
                .objectName(objectName)
                .build();

        return client.getObject(request);
    }
    public String getBucketName() {
        return bucketName;
    }
}