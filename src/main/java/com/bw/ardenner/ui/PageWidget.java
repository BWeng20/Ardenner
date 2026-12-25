package com.bw.ardenner.ui;

import com.bw.ardenner.model.Page;

/**
 * Shows a preview image of a page. Scales automatically to current size.
 */
public class PageWidget extends ImageWidget {

    /**
     * Page Number used only until page is rendered.
     */
    private int pageNr;
    private Page page;

    public PageWidget(int pageNr) {
        this.pageNr = pageNr;
        this.setAlternativeText("# " + pageNr);

    }

    public Page getPage() {
        return page;
    }

    public void setPage(Page page) {
        if (page != this.page) {
            if (page != null) {
                pageNr = page.pageNb;
                this.setAlternativeText("# " + pageNr);
            }
            this.page = page;
            setScale(page.scale);
            setImage(page.shownImage());
        }
    }

    public int getPageNumber() {
        return pageNr;
    }

    @Override
    public String toString() {
        StringBuilder stringBuilder = new StringBuilder();
        stringBuilder.append("Page ").append(pageNr).append(" selected:").append(isSelected());
        if (page != null && page.shownImage() != null)
            stringBuilder.append(" image ").append(page.shownImage().getWidth()).append(" x ")
                    .append(page.shownImage().getHeight());
        return stringBuilder.toString();
    }

}
