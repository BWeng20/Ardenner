package com.bw.ardenner.model;

public interface PdfLoadWorker {

    void execute();

    void cancel();

    boolean isFinished();

}
