package dev.zht.einkreader;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.List;

/** 同步控制区：局域网共享/发现 + progress.json 导出/导入 */
final class SyncControls {
    interface Host {
        void refreshShelf();
        void showOverlay(String title, String hint, JComponent content, Runnable onClose);
    }

    private SyncControls() {}

    private static String wrap(String s) {
        return "<html><body style='width:420px'>" + s.replace("&", "&amp;").replace("<", "&lt;") + "</body></html>";
    }

    static JComponent create(final Host host) {
        final JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        Ui.bg(p, "bg");
        p.setAlignmentX(JComponent.LEFT_ALIGNMENT);

        final JLabel status = new JLabel();
        status.setFont(Theme.ui(13));
        Ui.fg(status, "dim");
        status.setAlignmentX(JComponent.LEFT_ALIGNMENT);

        final Ui.Btn shareBtn = new Ui.Btn("");
        final Runnable refreshStatus = new Runnable() {
            @Override public void run() {
                if (LanSync.isRunning()) {
                    status.setText(wrap("本机共享中：" + LanSync.localIp() + ":" + LanSync.activePort()
                            + "（保持程序运行，同一 Wi-Fi 的安卓端可发现并同步）"));
                    Ui.fg(status, "green");
                    shareBtn.setText("关闭共享");
                } else {
                    status.setText(wrap("未开启共享。电脑和手机连同一 Wi-Fi：电脑开启共享后手机点「发现并同步」；"
                            + "或手机开启共享后电脑点「发现并同步」。也可用 Syncthing 同步 progress.json。"));
                    Ui.fg(status, "dim");
                    shareBtn.setText("开启共享");
                }
            }
        };
        refreshStatus.run();

        shareBtn.addActionListener(e -> {
            if (LanSync.isRunning()) {
                LanSync.stop();
            } else {
                String addr = LanSync.start();
                if (addr == null) {
                    status.setText("开启共享失败（端口被占用？）");
                    Ui.fg(status, "red");
                    return;
                }
            }
            refreshStatus.run();
            p.revalidate();
            p.repaint();
        });

        JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        Ui.bg(row1, "bg");
        row1.setAlignmentX(JComponent.LEFT_ALIGNMENT);
        row1.add(shareBtn);
        row1.add(Ui.btn("发现设备并同步…", new Runnable() {
            @Override public void run() { discoverAndSync(host, status); }
        }));
        p.add(status);
        p.add(row1);

        p.add(Box.createVerticalStrut(4));
        JLabel fileLabel = new JLabel("同步文件：" + SyncStore.displayPath());
        fileLabel.setFont(Theme.ui(13));
        Ui.fg(fileLabel, "dim");
        fileLabel.setAlignmentX(JComponent.LEFT_ALIGNMENT);
        p.add(fileLabel);

        JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        Ui.bg(row2, "bg");
        row2.setAlignmentX(JComponent.LEFT_ALIGNMENT);
        row2.add(Ui.btn("导出进度", new Runnable() {
            @Override public void run() {
                int n = SyncStore.export();
                status.setText(n >= 0 ? "已导出 " + n + " 本到 progress.json" : "导出失败");
                Ui.fg(status, n >= 0 ? "green" : "red");
            }
        }));
        row2.add(Ui.btn("从文件导入合并", new Runnable() {
            @Override public void run() {
                int n = SyncStore.importFromFile();
                if (n >= 0) {
                    status.setText(wrap("已合并 " + n + " 本进度"));
                    Ui.fg(status, "green");
                    host.refreshShelf();
                } else {
                    status.setText(wrap("没有找到可导入的 progress.json"));
                    Ui.fg(status, "yellow");
                }
            }
        }));
        p.add(row2);
        return p;
    }

    private static void discoverAndSync(final Host host, final JLabel status) {
        status.setText(wrap("正在局域网内发现设备…"));
        Ui.fg(status, "yellow");
        new Thread(new Runnable() {
            @Override public void run() {
                final List<LanSync.Device> devs = LanSync.discover(2600);
                SwingUtilities.invokeLater(new Runnable() {
                    @Override public void run() {
                        if (devs.isEmpty()) {
                            status.setText(wrap("未发现设备：确认同一 Wi-Fi、对方已开启共享、路由器未开 AP 隔离"));
                            Ui.fg(status, "yellow");
                            return;
                        }
                        if (devs.size() == 1) {
                            runSync(devs.get(0), host, status);
                            return;
                        }
                        StringBuilder sb = new StringBuilder("发现 " + devs.size() + " 台设备，选择要同步的设备：");
                        for (int i = 0; i < devs.size(); i++) {
                            sb.append("<br>  ").append(i + 1).append(". ").append(devs.get(i));
                        }
                        status.setText(wrap(sb.toString()));
                        Ui.fg(status, "accent");
                        JPanel list = new JPanel();
                        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
                        Ui.bg(list, "bg");
                        list.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
                        for (int i = 0; i < devs.size(); i++) {
                            final LanSync.Device d = devs.get(i);
                            list.add(Ui.accentBtn((i + 1) + ". " + d, new Runnable() {
                                @Override public void run() {
                                    runSync(d, host, status);
                                }
                            }));
                        }
                        JComponent listComp = list;
                        host.showOverlay("选择要同步的设备", "点击设备开始双向同步", listComp, null);
                    }
                });
            }
        }, "LanSync-Discover").start();
    }

    private static void runSync(final LanSync.Device dev, final Host host, final JLabel status) {
        status.setText(wrap("正在与 " + dev.name + " 同步…"));
        Ui.fg(status, "yellow");
        new Thread(new Runnable() {
            @Override public void run() {
                final LanSync.SyncResult r = LanSync.syncWith(dev);
                SwingUtilities.invokeLater(new Runnable() {
                    @Override public void run() {
                        status.setText(wrap(r.message));
                        Ui.fg(status, r.ok ? "green" : "red");
                        host.refreshShelf();
                    }
                });
            }
        }, "LanSync-Sync").start();
    }
}
