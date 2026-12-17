package com.freeutils.homeautomation.network;

public interface ApiCallback<T> {
    void onSuccess(T result);
    void onError(String message);
}
