package com.javaee.documentservice.file.exception;

/**
 * 文件权限异常
 */
public class FilePermissionException extends RuntimeException {

    public FilePermissionException(String message) {
        super(message);
    }

    public FilePermissionException(String message, Throwable cause) {
        super(message, cause);
    }

}
