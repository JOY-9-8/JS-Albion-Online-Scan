using System;
using System.Collections.Generic;
using System.ComponentModel;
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
    private readonly PcConfig _cfg;
    private readonly PcEngine _engine;
    private MiniOverlayWindow? _overlay;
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
        _engine.UpdateRoomSettings(_cfg.ServerUrl, _cfg.RoomId, _cfg.RoomSecret, _cfg.MinIpFilter, _cfg.MinSilverFilter, _cfg.IgnoreSameGuild);

        _overlay = new MiniOverlayWindow(_cfg);
        _overlay.LockChanged += locked =>
        {
            _suppressUiEvents = true;
            ChkOverlayLock.IsChecked = locked;
            _suppressUiEvents = false;
        };

        LoadConfigToUi();
        ApplyLanguage();
        StartPacketCapture();
        _ = HotspotHttpServer.RunHttpServerAsync(_engine, _cts.Token);
        _ = VerifyAuthOnStartAsync();

        if (_cfg.OverlayVisible) _overlay.Show();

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
        ChkOverlayVisible.IsChecked = _cfg.OverlayVisible;
        ChkMessengerMode.IsChecked = _cfg.MessengerNotifyMode;
        ChkOverlayLock.IsChecked = _cfg.OverlayClickThrough;
        SldOpacity.Value = Math.Clamp(_cfg.OverlayOpacity, 0.35, 1.0);
        SldOverlayWidth.Value = Math.Clamp(_cfg.OverlayWidth, 240, 720);
        SldOverlayHeight.Value = Math.Clamp(_cfg.OverlayHeight, 180, 650);
        UpdateSizeLabels();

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
        LblVipTitle.Text = PcI18n.T(l, "vip_status");
        BtnLogin.Content = PcI18n.T(l, "login");
        BtnRegister.Content = PcI18n.T(l, "register");
        BtnLogout.Content = PcI18n.T(l, "logout");
        BtnRedeemKey.Content = PcI18n.T(l, "redeem_key");
        BtnInstallNpcap.Content = PcI18n.T(l, "install_npcap");
        ChkOverlayVisible.Content = PcI18n.T(l, "overlay_toggle");
        ChkOverlayLock.Content = PcI18n.T(l, "overlay_lock");
        BtnResetOverlayPos.Content = PcI18n.T(l, "overlay_reset");
        LblRoomTitle.Text = PcI18n.T(l, "room_title");
        BtnSaveSettings.Content = PcI18n.T(l, "save_settings");
        UpdateSizeLabels();
        _overlay?.ApplyLanguage();
    }

    private void UpdateSizeLabels()
    {
        string l = _cfg.Language;
        LblOverlayWidth.Text = $"{PcI18n.T(l, "width_label")}: {(int)Math.Round(_cfg.OverlayWidth)}px";
        LblOverlayHeight.Text = $"{PcI18n.T(l, "height_label")}: {(int)Math.Round(_cfg.OverlayHeight)}px";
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
        TxtSubStatus.Text = $"v{AutoUpdater.CurrentVersion} · {snap.CurrentCity}";
        TxtLiveLog.Text = snap.LastLog;
        if (_overlay != null && _overlay.IsVisible) _overlay.RenderSnapshot(snap);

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
                    string eq = qa.EquipmentUniqueNames.Count > 0 ? string.Join(", ", qa.EquipmentUniqueNames.Take(4)) : "-";
                    MessengerToastWindow.ShowToast(
                        $"JS TOOL · Scout ({qa.Reporter})",
                        $"{qa.PlayerName}{guild}",
                        $"⚔️ {qa.ItemPower} IP · 💰 ~{qa.EstValue:N0} · {qa.ZoneName}",
                        eq);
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
                    string eq = c.EquipmentUniqueNames.Count > 0 ? string.Join(", ", c.EquipmentUniqueNames.Take(4)) : "-";
                    MessengerToastWindow.ShowToast(
                        "JS TOOL · Inspect",
                        $"{c.PlayerName}{guild}",
                        $"⚔️ {c.ItemPower} IP · 💰 ~{c.EstimatedGearValue:N0}",
                        eq);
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
            TxtVipBadge.Text = res.Active ? $"✅ VIP: {res.RemainingText} ({res.Devices.Count}/2)" : $"⚠️ Hết hạn ({res.Devices.Count}/2)";
            TxtVipBadge.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString(res.Active ? "#10B981" : "#F59E0B"));
            BtnLogout.Visibility = Visibility.Visible;
        }
        else
        {
            TxtVipBadge.Text = string.IsNullOrWhiteSpace(res.Error) ? "Chưa đăng nhập" : res.Error;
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
                $"{res.Error}\n\nGỡ thiết bị cũ: {first.DeviceName} ({first.Platform}) và đăng nhập máy này?",
                "Giới hạn 2 thiết bị", MessageBoxButton.YesNo, MessageBoxImage.Warning);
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
        TxtVipBadge.Text = "Đã đăng xuất";
        BtnLogout.Visibility = Visibility.Collapsed;
    }

    private async void BtnRedeemKey_Click(object sender, RoutedEventArgs e)
    {
        var res = await PcAuthClient.RedeemKeyAsync(_cfg, TxtKeyCode.Text);
        UpdateVipUi(res);
        MessageBox.Show(res.Ok ? res.Message : res.Error, "VIP Key");
    }

    private void BtnInstallNpcap_Click(object sender, RoutedEventArgs e) => NpcapHelper.OpenNpcapDownload();

    private void ChkOverlay_Changed(object sender, RoutedEventArgs e)
    {
        if (_suppressUiEvents || _overlay == null) return;
        _cfg.OverlayVisible = ChkOverlayVisible.IsChecked == true;
        _cfg.Save();
        if (_cfg.OverlayVisible) _overlay.Show(); else _overlay.Hide();
    }

    private void ChkMessenger_Changed(object sender, RoutedEventArgs e)
    {
        if (_suppressUiEvents) return;
        _cfg.MessengerNotifyMode = ChkMessengerMode.IsChecked == true;
        _cfg.Save();
    }

    private void BtnTestMessenger_Click(object sender, RoutedEventArgs e)
    {
        MessengerToastWindow.ShowToast(
            "JS TOOL · Scout",
            "EnemyGanker [Guild B]",
            "⚔️ 1,480 IP · 💰 ~2,850,000 · Morgana's Rest (N)",
            "T8_MAIN_DAGGER, T8_HEAD_LEATHER, T8_ARMOR_PLATE");
    }

    private void ChkLock_Changed(object sender, RoutedEventArgs e)
    {
        if (_suppressUiEvents || _overlay == null) return;
        _overlay.SetClickThrough(ChkOverlayLock.IsChecked == true);
        _cfg.Save();
    }

    private void SldOpacity_ValueChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
    {
        if (_suppressUiEvents || _overlay == null) return;
        _cfg.OverlayOpacity = e.NewValue;
        _overlay.Opacity = e.NewValue;
        _cfg.Save();
    }

    private void SldOverlaySize_ValueChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
    {
        if (_suppressUiEvents || _overlay == null) return;
        _cfg.OverlayWidth = Math.Clamp(SldOverlayWidth.Value, 240, 720);
        _cfg.OverlayHeight = Math.Clamp(SldOverlayHeight.Value, 180, 650);
        _overlay.Width = _cfg.OverlayWidth;
        _overlay.Height = _cfg.OverlayHeight;
        UpdateSizeLabels();
        _cfg.Save();
    }

    private void BtnResetOverlayPos_Click(object sender, RoutedEventArgs e)
    {
        if (_overlay == null) return;
        _cfg.OverlayX = 24;
        _cfg.OverlayY = 24;
        _cfg.OverlayWidth = 340;
        _cfg.OverlayHeight = 270;
        _overlay.Left = 24;
        _overlay.Top = 24;
        _overlay.Width = 340;
        _overlay.Height = 270;
        _suppressUiEvents = true;
        SldOverlayWidth.Value = 340;
        SldOverlayHeight.Value = 270;
        _suppressUiEvents = false;
        UpdateSizeLabels();
        _cfg.Save();
    }

    private void BtnSaveSettings_Click(object sender, RoutedEventArgs e)
    {
        _cfg.RoomId = TxtRoomId.Text.Trim().ToUpperInvariant();
        _cfg.RoomSecret = TxtRoomSecret.Text.Trim();
        _cfg.MinIpFilter = int.TryParse(TxtMinIp.Text, out var mip) ? Math.Max(0, mip) : 0;
        _cfg.MinSilverFilter = long.TryParse(TxtMinSilver.Text, out var ms) ? Math.Max(0, ms) : 0;
        _cfg.IgnoreSameGuild = ChkIgnoreSameGuild.IsChecked == true;
        _cfg.Save();
        _engine.UpdateRoomSettings(_cfg.ServerUrl, _cfg.RoomId, _cfg.RoomSecret, _cfg.MinIpFilter, _cfg.MinSilverFilter, _cfg.IgnoreSameGuild);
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
        _overlay?.Close();
        foreach (var dev in _openDevices)
        {
            try { dev.StopCapture(); dev.Close(); } catch { }
        }
    }
}
