using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.Linq;
using System.Text;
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
    private LiveSnapshotDto? _lastSnap;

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
            _cfg.SendInspectToDiscord,
            _cfg.NapList,
            _cfg.CustomScoutPos);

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
        TxtNapList.Text = _cfg.NapList;
        TxtCustomPos.Text = _cfg.CustomScoutPos;
        ChkIgnoreSameGuild.IsChecked = _cfg.IgnoreSameGuild;
        ChkMessengerMode.IsChecked = _cfg.MessengerNotifyMode;
        ChkSendDiscord.IsChecked = _cfg.SendInspectToDiscord;
        UpdateDiscordToggleButtons();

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

    private void UpdateDiscordToggleButtons()
    {
        bool on = _cfg.SendInspectToDiscord;
        BtnToggleDiscordTop.Content = on ? "🤖 Discord: ON" : "🤖 Discord: OFF";
        BtnToggleDiscordTop.Background = new SolidColorBrush((Color)ColorConverter.ConvertFromString(on ? "#166534" : "#334155"));
    }

    private void ApplyLanguage()
    {
        string l = _cfg.Language;
        Title = PcI18n.T(l, "app_title");
        TxtAppTitle.Text = PcI18n.T(l, "app_title");
        LblLanguage.Text = PcI18n.T(l, "language") + ":";
        BtnUpdate.Content = PcI18n.T(l, "check_update");
        BtnTab0.Content = "📊 " + PcI18n.T(l, "tab_dashboard");
        BtnTab5.Content = "📖 " + PcI18n.T(l, "tab_guide");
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
        ScrollViewer[] panels = { Panel0, Panel1, Panel2, Panel3, Panel4, Panel5 };
        Button[] btns = { BtnTab0, BtnTab1, BtnTab2, BtnTab3, BtnTab4, BtnTab5 };
        var goldBg = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#D4AF37"));
        var darkFg = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#090D16"));
        var normalBg = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#1E293B"));
        var lightFg = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#F8FAFC"));
        for (int i = 0; i < panels.Length; i++)
        {
            panels[i].Visibility = i == idx ? Visibility.Visible : Visibility.Collapsed;
            btns[i].Background = i == idx ? goldBg : normalBg;
            btns[i].Foreground = i == idx ? darkFg : lightFg;
        }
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
        _lastSnap = snap;
        string nic = string.IsNullOrEmpty(_activeNicName) ? $"{_openDevices.Count} NICs" : _activeNicName;
        TxtCaptureInfo.Text = $"Packets: {snap.PacketsScanned:N0} · NIC: {nic}";
        TxtSubStatus.Text = $"v{AutoUpdater.CurrentVersion}";
        TxtLiveStats.Text = $"⭐ Fame: {snap.RedFame:N0} ({snap.FamePerHour:N0}/h) · ⛏️ Gather: {snap.GatherCount:N0} · 🎣 Fishing: {snap.FishingCount:N0} · 💰 Silver: {snap.SilverGained:N0}";
        TxtLiveLog.Text = snap.LastLog;

        // DPS Tab
        if (Panel1.Visibility == Visibility.Visible)
            TxtDpsBody.Text = BuildDpsDisplayText(snap);

        // Gather & Loot Tab
        if (Panel2.Visibility == Visibility.Visible)
        {
            var sb = new StringBuilder();
            sb.AppendLine($"⛏️ Gather: {snap.GatherCount:N0} · Fame: {snap.GatherFame:N0} · Profit: {snap.GatherProfit:N0} ({snap.GatherProfitPerHour:N0}/h)");
            sb.AppendLine($"🎣 Fishing: {snap.FishingCount:N0} · Fishing Fame: {snap.FishingFame:N0}");
            if (snap.TopGathered.Count > 0)
            {
                sb.AppendLine("\nTop Gathered:");
                foreach (var g in snap.TopGathered.Take(10))
                    sb.AppendLine($"• {g.DisplayName} x{g.Quantity:N0} (~{g.EstimatedValue:N0})");
            }
            var allLoot = snap.SelfLoot.Concat(snap.OtherLoot).Take(20).ToList();
            if (allLoot.Count > 0)
            {
                sb.AppendLine("\n🎒 Recent Loot:");
                foreach (var l in allLoot)
                    sb.AppendLine($"• [{l.Looter}] {l.ItemName} x{l.Quantity} ({l.TimeText})");
            }
            TxtGatherLootBody.Text = sb.ToString().TrimEnd();
        }

        // Inspect & Party Tab
        if (Panel3.Visibility == Visibility.Visible)
        {
            var sb = new StringBuilder();
            if (snap.PartyRoster.Count > 0)
            {
                sb.AppendLine($"👥 Party ({snap.PartyRoster.Count}):");
                foreach (var p in snap.PartyRoster)
                    sb.AppendLine($"• {p.RoleLabel} {p.Name} · {p.ItemPower} IP");
                sb.AppendLine();
            }
            sb.AppendLine($"🔍 Inspect History ({snap.CheckLog.Count}):");
            if (snap.CheckLog.Count == 0) sb.AppendLine("No inspect records yet.");
            foreach (var c in snap.CheckLog.Take(20))
            {
                string g = string.IsNullOrWhiteSpace(c.GuildName) ? "" : $" [{c.GuildName}]";
                sb.AppendLine($"• [{c.TimeText}] {c.PlayerName}{g} · {c.ItemPower} IP · ~{c.EstimatedGearValue:N0} Silver");
            }
            TxtInspectPartyBody.Text = sb.ToString().TrimEnd();
        }

        // Map & Ava Tab
        if (Panel4.Visibility == Visibility.Visible)
        {
            TxtMapBody.Text = string.IsNullOrWhiteSpace(snap.MapSummaryText)
                ? "Waiting for zone change..."
                : snap.MapSummaryText;
        }

        if (_cfg.MessengerNotifyMode && snap.RemoteAlertBatch.Count > 0)
        {
            foreach (var qa in snap.RemoteAlertBatch)
            {
                if (string.IsNullOrWhiteSpace(qa.PlayerName)) continue;
                string ally = string.IsNullOrWhiteSpace(qa.AllianceName) ? "" : $" [{qa.AllianceName}]";
                string guild = string.IsNullOrWhiteSpace(qa.GuildName) ? "" : $" [{qa.GuildName}]";
                string dir = string.IsNullOrWhiteSpace(qa.Direction) ? "" : $" ({qa.Direction})";
                string loc = string.IsNullOrWhiteSpace(qa.ZoneName) ? "" : $" · 🗺️ {qa.ZoneName}{dir}";
                if (qa.EventType == "scout_died")
                {
                    MessengerToastWindow.ShowToast(
                        "JS TOOL · 💀 SCOUT ĐÃ CHẾT",
                        string.IsNullOrWhiteSpace(qa.Reporter) ? qa.PlayerName : qa.Reporter,
                        $"🗡️ Killer: {(string.IsNullOrWhiteSpace(qa.KillerName) ? "Unknown" : qa.KillerName)}{loc}",
                        Array.Empty<string>());
                }
                else if (qa.EventType == "join")
                {
                    MessengerToastWindow.ShowToast(
                        $"JS TOOL · 🟢 JOIN ({qa.Reporter})",
                        $"{qa.PlayerName}{ally}{guild}",
                        $"⚔️ {qa.ItemPower} IP{loc}",
                        qa.EquipmentUniqueNames);
                }
                else if (qa.EventType == "out")
                {
                    MessengerToastWindow.ShowToast(
                        $"JS TOOL · 🚪 OUT MAP ({qa.Reporter})",
                        $"{qa.PlayerName}{ally}{guild}",
                        $"⚔️ {qa.ItemPower} IP{loc}",
                        qa.EquipmentUniqueNames);
                }
                else
                {
                    MessengerToastWindow.ShowToast(
                        $"JS TOOL · Scout ({qa.Reporter})",
                        $"{qa.PlayerName}{ally}{guild}",
                        $"⚔️ {qa.ItemPower} IP · 💰 ~{qa.EstValue:N0}{loc}",
                        qa.EquipmentUniqueNames);
                }
            }
        }
    }

    private static string BuildDpsDisplayText(LiveSnapshotDto snap)
    {
        if (snap.PartyDps.Count == 0 && snap.OtherDps.Count == 0)
            return "No combat damage / healing data yet.";
        var sb = new StringBuilder();
        if (snap.PartyDps.Count > 0)
        {
            sb.AppendLine("👥 Party DPS:");
            int i = 1;
            foreach (var m in snap.PartyDps)
            {
                string heal = m.Healing > 0 ? $" | 💚 {m.Healing:N0} ({m.Hps:N0}/s)" : "";
                sb.AppendLine($"{i++}. {m.Name} [{m.Role}]: ⚔️ {m.Damage:N0} ({m.Dps:N0}/s · {m.Pct}%){heal}");
            }
        }
        if (snap.OtherDps.Count > 0)
        {
            if (sb.Length > 0) sb.AppendLine();
            sb.AppendLine("👤 Other Players:");
            int i = 1;
            foreach (var m in snap.OtherDps)
                sb.AppendLine($"{i++}. {m.Name}: ⚔️ {m.Damage:N0} ({m.Dps:N0}/s · {m.Pct}%)");
        }
        return sb.ToString().TrimEnd();
    }

    private void BtnCopyDps_Click(object sender, RoutedEventArgs e)
    {
        if (_lastSnap == null) return;
        string txt = BuildDpsDisplayText(_lastSnap);
        Clipboard.SetText(txt);
        MessageBox.Show("Copied DPS report to clipboard!", "JS TOOL");
    }

    private void BtnCopyInspect_Click(object sender, RoutedEventArgs e)
    {
        if (_lastSnap == null || _lastSnap.CheckLog.Count == 0)
        {
            MessageBox.Show("No Inspect data to copy.", "JS TOOL");
            return;
        }
        var sb = new StringBuilder();
        foreach (var c in _lastSnap.CheckLog.Take(8))
        {
            string allyGuild = string.Join(" ", new[] {
                string.IsNullOrWhiteSpace(c.AllianceName) ? "" : $"[{c.AllianceName}]",
                c.GuildName
            }.Where(s => !string.IsNullOrWhiteSpace(s)));
            if (string.IsNullOrWhiteSpace(allyGuild)) allyGuild = "No Guild";
            string cleanName = System.Text.RegularExpressions.Regex.Replace(
                c.PlayerName.Replace("📡 ", ""), @"\s*\([^)]*\)$", "").Trim();
            string mapName = string.IsNullOrWhiteSpace(c.ZoneName) ? "Unknown" : c.ZoneName;
            string est = c.EstimatedGearValue > 0 ? $"{c.EstimatedGearValue:N0}" : "0";
            string gear = c.EquipmentUniqueNames.Count > 0 ? string.Join(", ", c.EquipmentUniqueNames.Take(8)) : "N/A";
            sb.AppendLine($"GUILD: {allyGuild} | NAME: {cleanName} | Map: {mapName} | IP: {c.ItemPower} | EST: {est} | GEAR: {gear}");
        }
        Clipboard.SetText(sb.ToString().TrimEnd());
        MessageBox.Show("Copied Inspect!", "JS TOOL");
    }

    private void BtnResetSession_Click(object sender, RoutedEventArgs e) => _engine.ResetSession();
    private void BtnClearMap_Click(object sender, RoutedEventArgs e) => _engine.ClearAvaLinks();

    private void BtnToggleDiscordTop_Click(object sender, RoutedEventArgs e)
    {
        _cfg.SendInspectToDiscord = !_cfg.SendInspectToDiscord;
        _suppressUiEvents = true;
        ChkSendDiscord.IsChecked = _cfg.SendInspectToDiscord;
        _suppressUiEvents = false;
        _cfg.Save();
        UpdateDiscordToggleButtons();
        _engine.UpdateRoomSettings(
            _cfg.ServerUrl, _cfg.RoomId, _cfg.RoomSecret,
            _cfg.MinIpFilter, _cfg.MinSilverFilter, _cfg.IgnoreSameGuild,
            _cfg.SendInspectToDiscord);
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
            TxtVipBadge.Text = res.Active ? $"✅ VIP: {res.RemainingText} ({res.Devices.Count}/3)" : $"⚠️ Expired ({res.Devices.Count}/3)";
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
                "Device Limit (Max 3)", MessageBoxButton.YesNo, MessageBoxImage.Warning);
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
        UpdateDiscordToggleButtons();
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
        _cfg.NapList = TxtNapList.Text.Trim();
        _cfg.CustomScoutPos = TxtCustomPos.Text.Trim();
        _cfg.SendInspectToDiscord = ChkSendDiscord.IsChecked == true;
        _cfg.Save();
        UpdateDiscordToggleButtons();
        _engine.UpdateRoomSettings(
            _cfg.ServerUrl, _cfg.RoomId, _cfg.RoomSecret,
            _cfg.MinIpFilter, _cfg.MinSilverFilter, _cfg.IgnoreSameGuild,
            _cfg.SendInspectToDiscord, _cfg.NapList, _cfg.CustomScoutPos);
        _engine.SyncNapToRoomAsync(_cfg.NapList);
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
