using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Threading;
using PacketDotNet;
using SharpPcap;

namespace JSAlbionPcScanner;

public partial class MainWindow : Window
{
    private const string SbiForumUrl = "https://forum.albiononline.com/index.php/Thread/124819-Regarding-3rd-Party-Software-and-Network-Traffic-aka-do-not-cheat-Update-16-45-U/";
    private readonly PcConfig _cfg;
    private readonly PcEngine _engine;
    private readonly List<ILiveDevice> _openDevices = new();
    private readonly CancellationTokenSource _cts = new();
    private readonly DispatcherTimer _uiTimer;
    private string _activeNicName = "";
    private bool _suppressUiEvents = true;
    private string _lastToastKey = "";

    public MainWindow()
    {
        _suppressUiEvents = true;
        InitializeComponent();
        _cfg = PcConfig.Load();
        _engine = new PcEngine();
        _engine.Initialize();
        _engine.UpdateRoomSettings(
            _cfg.ServerUrl,
            _cfg.RoomId,
            _cfg.RoomSecret,
            _cfg.MinIpFilter,
            _cfg.MinSilverFilter,
            _cfg.IgnoreSameGuild,
            _cfg.SendInspectToDiscord);

        LoadConfigToUi();
        ApplyLanguage();
        StartPacketCapture();
        _ = HotspotHttpServer.RunHttpServerAsync(_engine, _cts.Token);
        _ = VerifyAuthOnStartAsync();

        _uiTimer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(500) };
        _uiTimer.Tick += (_, _) => RefreshLiveUi();
        _uiTimer.Start();
    }

    private void LoadConfigToUi()
    {
        _suppressUiEvents = true;
        TxtUser.Text = _cfg.Username;
        TxtRoomId.Text = _cfg.RoomId;
        TxtRoomSecret.Text = _cfg.RoomSecret;
        TxtMinIp.Text = _cfg.MinIpFilter.ToString();
        TxtMinSilver.Text = _cfg.MinSilverFilter.ToString();
        ChkIgnoreSameGuild.IsChecked = _cfg.IgnoreSameGuild;
        ChkMessengerMode.IsChecked = _cfg.MessengerNotifyMode;
        ChkSendDiscord.IsChecked = _cfg.SendInspectToDiscord;

        foreach (ComboBoxItem item in CmbLanguage.Items)
        {
            if (item.Tag?.ToString() == _cfg.Language)
            {
                CmbLanguage.SelectedItem = item;
                break;
            }
        }
        _suppressUiEvents = false;
    }

    private void ApplyLanguage()
    {
        string l = _cfg.Language;
        Title = PcI18n.T(l, "app_title");
        TxtAppTitle.Text = PcI18n.T(l, "app_title");
        LblLanguage.Text = PcI18n.T(l, "language") + ":";
        BtnUpdate.Content = PcI18n.T(l, "check_update");
        BtnTabDashboard.Content = "📊 " + PcI18n.T(l, "tab_dashboard");
        BtnTabGuide.Content = "📖 " + PcI18n.T(l, "tab_guide");
        LblVipTitle.Text = PcI18n.T(l, "vip_status");
        BtnLogin.Content = PcI18n.T(l, "login");
        BtnRegister.Content = PcI18n.T(l, "register");
        BtnLogout.Content = PcI18n.T(l, "logout");
        BtnRedeemKey.Content = PcI18n.T(l, "redeem_key");
        BtnInstallNpcap.Content = PcI18n.T(l, "install_npcap");
        ChkSendDiscord.Content = PcI18n.T(l, "send_discord_toggle");
        BtnTestMessenger.Content = "🔔 " + PcI18n.T(l, "test_messenger");
        LblRoomTitle.Text = PcI18n.T(l, "room_title");
        BtnSaveSettings.Content = PcI18n.T(l, "save_settings");
        TxtGuideBody.Text = PcI18n.T(l, "guide_text");
    }

    private void BtnTab_Click(object sender, RoutedEventArgs e)
    {
        if (sender is not Button btn || !int.TryParse(btn.Tag?.ToString(), out int idx)) return;
        PanelDashboard.Visibility = idx == 0 ? Visibility.Visible : Visibility.Collapsed;
        PanelGuide.Visibility = idx == 1 ? Visibility.Visible : Visibility.Collapsed;
        var goldBg = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#D4AF37"));
        var darkFg = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#090D16"));
        var normalBg = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#1E293B"));
        var lightFg = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#F8FAFC"));
        BtnTabDashboard.Background = idx == 0 ? goldBg : normalBg;
        BtnTabDashboard.Foreground = idx == 0 ? darkFg : lightFg;
        BtnTabGuide.Background = idx == 1 ? goldBg : normalBg;
        BtnTabGuide.Foreground = idx == 1 ? darkFg : lightFg;
    }

    private void BtnOpenForum_Click(object sender, RoutedEventArgs e)
    {
        try { Process.Start(new ProcessStartInfo(SbiForumUrl) { UseShellExecute = true }); } catch { }
    }

    private void StartPacketCapture()
    {
        if (!NpcapHelper.IsNpcapInstalled())
        {
            TxtNpcapStatus.Text = PcI18n.T(_cfg.Language, "npcap_missing");
            TxtNpcapStatus.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#EF4444"));
            BtnInstallNpcap.Visibility = Visibility.Visible;
            return;
        }

        TxtNpcapStatus.Text = PcI18n.T(_cfg.Language, "npcap_ok");
        TxtNpcapStatus.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#10B981"));
        BtnInstallNpcap.Visibility = Visibility.Collapsed;

        try
        {
            foreach (var dev in CaptureDeviceList.Instance)
            {
                if (NpcapHelper.ShouldIgnoreVirtualAdapter(dev.Description ?? dev.Name)) continue;
                try
                {
                    string nicLabel = dev.Description ?? dev.Name;
                    dev.OnPacketArrival += (_, e) =>
                    {
                        try
                        {
                            var raw = e.GetPacket();
                            var pkt = Packet.ParsePacket(raw.LinkLayerType, raw.Data);
                            var udp = pkt.Extract<UdpPacket>();
                            if (udp == null) return;
                            int sp = udp.SourcePort, dp = udp.DestinationPort;
                            if ((sp is >= 5055 and <= 5058) || (dp is >= 5055 and <= 5058))
                            {
                                var payload = udp.PayloadData;
                                if (payload != null && payload.Length >= 12)
                                {
                                    if (string.IsNullOrEmpty(_activeNicName)) _activeNicName = nicLabel;
                                    _engine.FeedUdpPayload(payload);
                                }
                            }
                        }
                        catch { }
                    };
                    dev.Open(DeviceModes.Promiscuous, 100);
                    dev.Filter = "udp port 5055 or udp port 5056 or udp port 5058";
                    dev.StartCapture();
                    _openDevices.Add(dev);
                }
                catch { }
            }
        }
        catch (Exception ex)
        {
            TxtNpcapStatus.Text = "Npcap Error: " + ex.Message;
            BtnInstallNpcap.Visibility = Visibility.Visible;
        }

        var ips = HotspotHttpServer.GetLocalIPv4s();
        TxtHotspotIps.Text = "iOS Hotspot: " + (ips.Count > 0 ? string.Join(" | ", ips.Select(ip => $"http://{ip}:8787")) : "http://192.168.137.1:8787");
    }

    private void RefreshLiveUi()
    {
        var snap = _engine.BuildSnapshot();
        string nic = string.IsNullOrEmpty(_activeNicName) ? $"{_openDevices.Count} NICs" : _activeNicName;
        TxtCaptureInfo.Text = $"Packets: {snap.PacketsScanned:N0} · NIC: {nic}";
        TxtSubStatus.Text = $"v{AutoUpdater.CurrentVersion}";
        TxtLiveStats.Text = $"⭐ Fame: {snap.RedFame:N0} ({snap.FamePerHour:N0}/h) · ⛏️ Gather: {snap.GatherCount:N0} · 🎣 Fishing: {snap.FishingCount:N0} · 💰 Silver: {snap.SilverGained:N0}";
        TxtLiveLog.Text = snap.LastLog;

        if (_cfg.MessengerNotifyMode)
        {
            if (snap.QuickCheckAlert != null && !string.IsNullOrWhiteSpace(snap.QuickCheckAlert.PlayerName))
            {
                var qa = snap.QuickCheckAlert;
                string key = $"QA:{qa.PlayerName}:{qa.ItemPower}:{qa.ZoneName}";
                if (key != _lastToastKey)
                {
                    _lastToastKey = key;
                    string guild = string.IsNullOrWhiteSpace(qa.GuildName) ? "" : $" [{qa.GuildName}]";
                    MessengerToastWindow.ShowToast(
                        $"JS TOOL · Scout ({qa.Reporter})",
                        $"{qa.PlayerName}{guild}",
                        $"⚔️ {qa.ItemPower} IP · 💰 ~{qa.EstValue:N0} · {qa.ZoneName}",
                        qa.EquipmentUniqueNames);
                }
            }
            else if (snap.CheckLog.Count > 0)
            {
                var c = snap.CheckLog[0];
                string key = $"CHK:{c.Guid}:{c.TimeText}:{c.ItemPower}";
                if (key != _lastToastKey)
                {
                    _lastToastKey = key;
                    string guild = string.IsNullOrWhiteSpace(c.GuildName) ? "" : $" [{c.GuildName}]";
                    MessengerToastWindow.ShowToast(
                        "JS TOOL · Inspect",
                        $"{c.PlayerName}{guild}",
                        $"⚔️ {c.ItemPower} IP · 💰 ~{c.EstimatedGearValue:N0}",
                        c.EquipmentUniqueNames);
                }
            }
        }
    }

    private async Task VerifyAuthOnStartAsync()
    {
        if (string.IsNullOrWhiteSpace(_cfg.Token)) return;
        var res = await PcAuthClient.VerifyAsync(_cfg);
        UpdateVipUi(res);
    }

    private void UpdateVipUi(AuthResponseDto res)
    {
        if (res.Ok)
        {
            TxtVipBadge.Text = res.Active ? $"✅ VIP: {res.RemainingText} ({res.Devices.Count}/2)" : $"⚠️ Expired ({res.Devices.Count}/2)";
            TxtVipBadge.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString(res.Active ? "#10B981" : "#F59E0B"));
            BtnLogout.Visibility = Visibility.Visible;
        }
        else
        {
            TxtVipBadge.Text = string.IsNullOrWhiteSpace(res.Error) ? "Not logged in" : res.Error;
            TxtVipBadge.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#EF4444"));
        }
    }

    private async void BtnLogin_Click(object sender, RoutedEventArgs e)
    {
        var res = await PcAuthClient.LoginAsync(_cfg, TxtUser.Text, TxtPass.Password);
        if (!res.Ok && res.Code == "DEVICE_LIMIT_REACHED" && res.Devices.Count > 0)
        {
            var first = res.Devices[0];
            var confirm = MessageBox.Show(
                $"{res.Error}\n\nUnlink old device: {first.DeviceName} ({first.Platform})?",
                "Device Limit (Max 2)", MessageBoxButton.YesNo, MessageBoxImage.Warning);
            if (confirm == MessageBoxResult.Yes)
            {
                await PcAuthClient.UnlinkDeviceAsync(_cfg, TxtUser.Text, TxtPass.Password, first.DeviceId);
                res = await PcAuthClient.LoginAsync(_cfg, TxtUser.Text, TxtPass.Password);
            }
        }
        UpdateVipUi(res);
    }

    private async void BtnRegister_Click(object sender, RoutedEventArgs e)
    {
        var res = await PcAuthClient.RegisterAsync(_cfg, TxtUser.Text, TxtPass.Password);
        UpdateVipUi(res);
    }

    private void BtnLogout_Click(object sender, RoutedEventArgs e)
    {
        _cfg.Token = "";
        _cfg.Save();
        TxtVipBadge.Text = "Logged out";
        BtnLogout.Visibility = Visibility.Collapsed;
    }

    private async void BtnRedeemKey_Click(object sender, RoutedEventArgs e)
    {
        var res = await PcAuthClient.RedeemKeyAsync(_cfg, TxtKeyCode.Text);
        UpdateVipUi(res);
        MessageBox.Show(res.Ok ? res.Message : res.Error, "VIP Key");
    }

    private void BtnInstallNpcap_Click(object sender, RoutedEventArgs e) => NpcapHelper.OpenNpcapDownload();

    private void ChkMessenger_Changed(object sender, RoutedEventArgs e)
    {
        if (_suppressUiEvents) return;
        _cfg.MessengerNotifyMode = ChkMessengerMode.IsChecked == true;
        _cfg.Save();
    }

    private void ChkSendDiscord_Changed(object sender, RoutedEventArgs e)
    {
        if (_suppressUiEvents) return;
        _cfg.SendInspectToDiscord = ChkSendDiscord.IsChecked == true;
        _cfg.Save();
        _engine.UpdateRoomSettings(
            _cfg.ServerUrl, _cfg.RoomId, _cfg.RoomSecret,
            _cfg.MinIpFilter, _cfg.MinSilverFilter, _cfg.IgnoreSameGuild,
            _cfg.SendInspectToDiscord);
    }

    private void BtnTestMessenger_Click(object sender, RoutedEventArgs e)
    {
        MessengerToastWindow.ShowToast(
            "JS TOOL · Scout",
            "EnemyGanker [Guild B]",
            "⚔️ 1,480 IP · 💰 ~2,850,000 · Morgana's Rest",
            new[] { "T8_MAIN_DAGGER", "T8_OFF_TORCH", "T8_HEAD_LEATHER_HELL", "T8_ARMOR_PLATE_SET3", "T8_SHOES_CLOTH_ROYAL", "T8_CAPEITEM_FW_MARTLOCK" });
    }

    private void BtnSaveSettings_Click(object sender, RoutedEventArgs e)
    {
        _cfg.RoomId = TxtRoomId.Text.Trim().ToUpperInvariant();
        _cfg.RoomSecret = TxtRoomSecret.Text.Trim();
        _cfg.MinIpFilter = int.TryParse(TxtMinIp.Text, out var mip) ? Math.Max(0, mip) : 0;
        _cfg.MinSilverFilter = long.TryParse(TxtMinSilver.Text, out var ms) ? Math.Max(0, ms) : 0;
        _cfg.IgnoreSameGuild = ChkIgnoreSameGuild.IsChecked == true;
        _cfg.SendInspectToDiscord = ChkSendDiscord.IsChecked == true;
        _cfg.Save();
        _engine.UpdateRoomSettings(
            _cfg.ServerUrl, _cfg.RoomId, _cfg.RoomSecret,
            _cfg.MinIpFilter, _cfg.MinSilverFilter, _cfg.IgnoreSameGuild,
            _cfg.SendInspectToDiscord);
        MessageBox.Show("OK", PcI18n.T(_cfg.Language, "save_settings"));
    }

    private void CmbLanguage_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (_suppressUiEvents) return;
        if (CmbLanguage.SelectedItem is ComboBoxItem item && item.Tag is string lang)
        {
            _cfg.Language = lang;
            _cfg.Save();
            ApplyLanguage();
        }
    }

    private async void BtnUpdate_Click(object sender, RoutedEventArgs e)
    {
        var (hasNew, latest, url, err) = await AutoUpdater.CheckUpdateAsync(_cfg);
        if (!string.IsNullOrEmpty(err))
        {
            MessageBox.Show(err, "Update");
            return;
        }
        if (!hasNew)
        {
            MessageBox.Show($"v{AutoUpdater.CurrentVersion} is latest.", "Update");
            return;
        }
        if (MessageBox.Show($"Update to v{latest}?", "Update", MessageBoxButton.YesNo) == MessageBoxResult.Yes)
        {
            if (await AutoUpdater.DownloadAndApplyUpdateAsync(url))
                Application.Current.Shutdown();
        }
    }

    private void Window_Closing(object? sender, CancelEventArgs e)
    {
        _cts.Cancel();
        _uiTimer.Stop();
        foreach (var dev in _openDevices)
        {
            try { dev.StopCapture(); dev.Close(); } catch { }
        }
    }
}
