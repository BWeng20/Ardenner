package com.bw.ardenner.ui.wizard;

import com.bw.ardenner.I18n;
import com.bw.ardenner.ui.HelpDialog;
import com.bw.ardenner.ui.RoundSvgButton;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.UnsavedWork;
import com.formdev.flatlaf.util.UIScale;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.CellRendererPane;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.border.CompoundBorder;
import javax.swing.border.TitledBorder;
import javax.swing.plaf.UIResource;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.ContainerAdapter;
import java.awt.event.ContainerEvent;
import java.awt.event.ContainerListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Path2D;
import java.util.Arrays;
import java.util.List;

/**
 * A dialog that leads through the steps of a wizard: the steps as a strip on the left (the current one marked
 * with an arrow to the right, the ones the user can't go to yet gray), the current step on the right, and below it the
 * problem line and the buttons. Next and Finish are only enabled if the step has no problems. A click in the strip goes
 * to a step the user has seen already. The text of the dialog is a little larger than elsewhere: a wizard is a tool of
 * its own that leads the user, also with readable text.
 */
public class WizardDialog extends JDialog implements UnsavedWork {

    private final List<WizardStep> steps;
    private final CardLayout cards = new CardLayout();
    private final JPanel stepPanel = new JPanel(cards);
    private final JLabel[] stepLabels;
    /**
     * The fonts of the steps in the strip, the current one in bold.
     */
    private final Font stepFont;
    private final Font currentStepFont;
    /**
     * The strip of the steps; it paints the arrow of the current one.
     */
    private final JPanel strip = new JPanel() {
        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            paintStrip((Graphics2D) g);
        }
    };
    private final JLabel problemLabel = new JLabel(" ");
    private final JButton back = new JButton(I18n.t("wizard.back"));
    private final JButton next = new JButton(I18n.t("wizard.next"));
    private final JButton finish = new JButton(I18n.t("wizard.finish"));
    private final JButton cancel = new JButton(I18n.t("wizard.cancel"));
    private final RoundSvgButton help = RoundSvgButton.createHelp();
    private String helpKey;
    /**
     * A tool of the wizard at the bottom of the strip, see {@link #addStripButton}; null if there is none.
     */
    private JButton stripButton;
    private int stripButtonFrom;
    /**
     * Asks the step for its problems while the dialog is shown: the step does not tell when something changed.
     */
    private final Timer poll = new Timer(300, e -> updateButtons());
    private int current = -1;
    /**
     * The last of the steps that were shown so far.
     */
    private int reached;
    private boolean finished;

    /**
     * @param owner The window the dialog belongs to.
     * @param title The title of the dialog, the name of the wizard.
     * @param steps At least one step, in the order they are shown.
     */
    public WizardDialog(Window owner, String title, List<WizardStep> steps) {
        super(owner, title, ModalityType.APPLICATION_MODAL);
        this.steps = steps;
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                cancel();
            }
        });

        strip.setLayout(new BoxLayout(strip, BoxLayout.Y_AXIS));
        strip.setBorder(BorderFactory.createEmptyBorder(12, 0, 12, 0));
        stepLabels = new JLabel[steps.size()];
        for (int i = 0; i < steps.size(); ++i) {
            stepLabels[i] = new JLabel((i + 1) + ". " + steps.get(i).title());
            stepLabels[i].setBorder(BorderFactory.createEmptyBorder(6, 14, 6, 14 + TIP));
            final int index = i;
            stepLabels[i].addMouseListener(new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e) && e.getComponent().contains(e.getPoint())
                            && index != current && stepLabels[index].isEnabled())
                        jumpTo(index);
                }
            });
            strip.add(stepLabels[i]);
            stepPanel.add(steps.get(i).component(), String.valueOf(i));
        }
        strip.add(Box.createVerticalGlue());
        stepPanel.setBorder(BorderFactory.createEmptyBorder(12, 14, 8, 12));

        // Help button like in the redaction dialog, only if the wizard has a help text (see setHelp).
        help.setToolTipText(I18n.t("common.help"));
        help.setVisible(false);
        help.addActionListener(e -> HelpDialog.show(this, helpKey, true));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        buttons.add(back);
        buttons.add(next);
        buttons.add(finish);
        buttons.add(cancel);
        JPanel bottom = new JPanel(new BorderLayout(0, 6));
        bottom.setBorder(BorderFactory.createEmptyBorder(8, 12, 12, 12));
        bottom.add(problemLabel, BorderLayout.NORTH);
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.add(help, BorderLayout.WEST);
        row.add(buttons, BorderLayout.CENTER);
        bottom.add(row, BorderLayout.CENTER);

        back.addActionListener(e -> goTo(neighbour(-1)));
        next.addActionListener(e -> {
            if (isComplete())
                goTo(neighbour(1));
        });
        finish.addActionListener(e -> {
            if (isComplete() && finish()) {
                finished = true;
                dispose();
            }
        });
        cancel.addActionListener(e -> cancel());

        add(strip, BorderLayout.WEST);
        add(stepPanel, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        enlargeAll(getContentPane());
        stepFont = stepLabels[0].getFont();
        currentStepFont = stepFont.deriveFont(Font.BOLD);
        // As wide as the widest step in bold: the strip doesn't change its width from step to step.
        int width = 0;
        for (JLabel label : stepLabels) {
            label.setFont(currentStepFont);
            width = Math.max(width, label.getPreferredSize().width);
        }
        for (JLabel label : stepLabels) {
            Dimension size = new Dimension(width, label.getPreferredSize().height);
            label.setPreferredSize(size);
            label.setMaximumSize(size);
        }
        getRootPane().setDefaultButton(next);
        goTo(0);
        pack();
        UI.place(this, owner);
    }

    /**
     * Called when the user presses Finish, on the last step. The wizard overrides it to do its work (e.g. to generate
     * the PDF and hand it over).
     *
     * @return False to keep the dialog open, e.g. if the work failed or the user declined.
     */
    protected boolean finish() {
        return true;
    }

    /**
     * The wizard overrides it to ask before entered data is lost.
     */
    @Override
    public boolean mayClose() {
        return true;
    }

    /**
     * Asks before entered data is lost.
     */
    protected final boolean askDiscard() {
        return JOptionPane.showConfirmDialog(this, I18n.t("wizard.discard"), getTitle(), JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION;
    }

    private void cancel() {
        if (mayClose())
            dispose();
    }

    /**
     * Shows the dialog and waits until it is closed. The other windows can't be used meanwhile.
     *
     * @return True if the user finished the wizard, false if they cancelled it.
     */
    public boolean run() {
        poll.start();
        setVisible(true);
        return finished;
    }

    /**
     * Shows the dialog beside the other windows, they can be used meanwhile. What {@link #finish} doesn't do has to be
     * done there: this returns at once.
     */
    public void open() {
        setModalityType(ModalityType.MODELESS);
        poll.start();
        setVisible(true);
    }

    @Override
    public void dispose() {
        poll.stop();
        super.dispose();
    }

    /**
     * How much larger the text of a wizard is, in points at 100 %; scaled like the rest of the user interface.
     */
    private static final float LARGER = 2;
    /**
     * The client property with the larger font a component got here.
     */
    private static final String LARGER_FONT = "WizardDialog.largerFont";
    /**
     * Gives the components that the steps add later, e.g. the findings of a check, the larger text, too.
     */
    private final ContainerListener added = new ContainerAdapter() {
        @Override
        public void componentAdded(ContainerEvent e) {
            enlargeAll(e.getChild());
        }
    };

    /**
     * Gives a component and all in it the larger text, once. The renderers of lists and tables are left out: they take
     * the font of their list or table.
     */
    private void enlargeAll(Component c) {
        if (c instanceof CellRendererPane)
            return;
        if (c instanceof JComponent j) {
            enlarge(j);
            for (Border border = j.getBorder(); border != null; ) {
                if (border instanceof TitledBorder titled && titled.getTitleFont() instanceof UIResource)
                    titled.setTitleFont(larger(titled.getTitleFont()));
                if (border instanceof CompoundBorder compound) {
                    if (compound.getInsideBorder() instanceof TitledBorder titled
                            && titled.getTitleFont() instanceof UIResource)
                        titled.setTitleFont(larger(titled.getTitleFont()));
                    border = compound.getOutsideBorder();
                } else
                    border = null;
            }
        }
        if (c instanceof Container container) {
            if (!Arrays.asList(container.getContainerListeners()).contains(added))
                container.addContainerListener(added);
            for (Component child : container.getComponents())
                enlargeAll(child);
        }
    }

    private static void enlarge(JComponent c) {
        // A component without a font of its own takes the one of its parent.
        if (!c.isFontSet() || c.getFont().equals(c.getClientProperty(LARGER_FONT)))
            return;
        Font font = c.getFont();
        Font larger = larger(font);
        c.putClientProperty(LARGER_FONT, larger);
        if (c instanceof JTable table)
            table.setRowHeight(Math.round(table.getRowHeight() * larger.getSize2D() / font.getSize2D()));
        c.setFont(larger);
    }

    /**
     * Whole points: with a fraction the letters are spaced unevenly.
     */
    private static Font larger(Font font) {
        return font.deriveFont((float) Math.round(font.getSize2D() + UIScale.scale(LARGER)));
    }

    /**
     * The width of the tip of the arrow of the current step.
     */
    private static final int TIP = 12;

    /**
     * The background of the strip, a little darker (in a dark theme lighter) than the dialog, and the arrow of the
     * current step in the color of a selection.
     */
    private void paintStrip(Graphics2D g) {
        Color background = strip.getBackground();
        Color foreground = UIManager.getColor("Label.foreground");
        g.setColor(mix(background, foreground == null ? Color.BLACK : foreground, 0.06));
        g.fillRect(0, 0, strip.getWidth(), strip.getHeight());
        if (current < 0)
            return;
        Rectangle r = stepLabels[current].getBounds();
        double right = strip.getWidth();
        double middle = r.y + r.height / 2.0;
        Path2D arrow = new Path2D.Double();
        arrow.moveTo(0, r.y);
        arrow.lineTo(right - TIP, r.y);
        arrow.lineTo(right, middle);
        arrow.lineTo(right - TIP, r.y + r.height);
        arrow.lineTo(0, r.y + r.height);
        arrow.closePath();
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setColor(selection("List.selectionBackground", new Color(38, 117, 191)));
        g2.fill(arrow);
        g2.dispose();
    }

    private static Color selection(String key, Color fallback) {
        Color color = UIManager.getColor(key);
        return color == null ? fallback : color;
    }

    private static Color mix(Color a, Color b, double share) {
        return new Color((int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * share),
                (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * share),
                (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * share));
    }

    /**
     * The index of the next step in the direction, past the skipped ones; -1 if there is none.
     */
    private int neighbour(int direction) {
        for (int i = current + direction; i >= 0 && i < steps.size(); i += direction)
            if (!steps.get(i).skipped())
                return i;
        return -1;
    }

    /**
     * Shows a step, e.g. the one a problem of the last step refers to.
     */
    public void goTo(int index) {
        if (index < 0 || index >= steps.size())
            return;
        current = index;
        reached = Math.max(reached, index);
        steps.get(index).onEnter();
        cards.show(stepPanel, String.valueOf(index));
        updateButtons();
    }

    /**
     * The index of the step that is shown.
     */
    public int step() {
        return current;
    }

    /**
     * Goes to the step the user clicked. Forward it is like Next several times: if a step before it isn't complete any
     * more, e.g. after a change in the current one, that step is shown.
     */
    private void jumpTo(int index) {
        if (index > current && !isComplete())
            return;
        for (int i = current + 1; i < index; ++i)
            if (!steps.get(i).skipped() && !steps.get(i).problems().isEmpty()) {
                goTo(i);
                return;
            }
        goTo(index);
    }

    /**
     * Shows the current step again, e.g. after its data was changed outside of it.
     */
    public void showStepAgain() {
        goTo(current);
    }

    /**
     * Adds a tool of the wizard at the bottom of the strip, below the steps, e.g. one for experts that is no step of
     * its own.
     *
     * @param fromStep The index of the first step the button is shown with.
     */
    public void addStripButton(JButton button, int fromStep) {
        stripButton = button;
        stripButtonFrom = fromStep;
        button.putClientProperty("JButton.buttonType", "toolBarButton");
        button.setHorizontalAlignment(SwingConstants.LEADING);
        // Indented like the steps.
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        row.setOpaque(false);
        row.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 0));
        row.add(button);
        enlargeAll(row);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
        strip.add(row);
        updateButtons();
    }

    /**
     * Shows a help button that opens the help text of a message key.
     */
    public void setHelp(String textKey) {
        helpKey = textKey;
        help.setVisible(textKey != null);
    }

    /**
     * Checks the step again, with what was typed last.
     */
    private boolean isComplete() {
        steps.get(current).endInput();
        updateButtons();
        return steps.get(current).problems().isEmpty();
    }

    private void updateButtons() {
        List<String> problems = steps.get(current).problems();
        boolean ok = problems.isEmpty();
        Color text = UIManager.getColor("Label.foreground");
        for (int i = 0; i < stepLabels.length; ++i) {
            stepLabels[i].setFont(i == current ? currentStepFont : stepFont);
            stepLabels[i].setForeground(i == current ? selection("List.selectionForeground", Color.WHITE) : text);
            // Those the user can go to: back always, forward again if nothing is missing here.
            boolean open = i <= (ok ? reached : current) && !steps.get(i).skipped();
            stepLabels[i].setEnabled(open);
            stepLabels[i].setCursor(open && i != current ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : null);
        }
        if (stripButton != null)
            stripButton.setVisible(current >= stripButtonFrom);
        strip.repaint();
        List<String> hints = steps.get(current).hints();
        if (ok && hints.isEmpty()) {
            problemLabel.setIcon(UI.getIcon("svg/status-ok"));
            problemLabel.setText(I18n.t("wizard.stepComplete"));
        } else if (ok) {
            problemLabel.setIcon(UI.getIcon("svg/status-warning"));
            problemLabel.setText(hints.get(0));
        } else {
            problemLabel.setIcon(UI.getIcon("svg/status-error"));
            problemLabel.setText(problems.get(0));
        }
        boolean last = current == steps.size() - 1;
        back.setEnabled(neighbour(-1) >= 0);
        next.setVisible(!last);
        next.setEnabled(ok);
        finish.setVisible(last);
        finish.setEnabled(ok);
        getRootPane().setDefaultButton(last ? finish : next);
    }
}
