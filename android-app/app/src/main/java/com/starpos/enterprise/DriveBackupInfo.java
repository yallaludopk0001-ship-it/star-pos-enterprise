
package com.starpos.enterprise;

public class DriveBackupInfo {

    private final String fileId;
    private final String fileName;
    private final String modifiedTime;
    private final String fileSize;

    public DriveBackupInfo(
            String fileId,
            String fileName,
            String modifiedTime,
            String fileSize
    ) {

        this.fileId = fileId;
        this.fileName = fileName;
        this.modifiedTime = modifiedTime;
        this.fileSize = fileSize;
    }

    public String getFileId() {
        return fileId;
    }

    public String getFileName() {
        return fileName;
    }

    public String getModifiedTime() {
        return modifiedTime;
    }

    public String getFileSize() {
        return fileSize;
    }
}
