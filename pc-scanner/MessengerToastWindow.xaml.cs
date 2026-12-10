using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net.Http;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;

namespace JSAlbionPcScanner;

public partial class MessengerToastWindow : Window
{
    private static MessengerToastWindow? _current;
    private static readonly HttpClient IconHttp = new() { Timeout = TimeSpan.FromSeconds(6) };
    private static readonly ConcurrentDictionary<string, BitmapImage?> IconCache = new();
    private readonly DispatcherTimer _autoCloseTimer;

    public MessengerToastWindow()
    {
        InitializeComponent();
        _autoCloseTimer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(5) };
        _autoCloseTimer.Tick += (_, _) =>
        {
            _autoCloseTimer.Stop();
            try { Close(); } catch { }
        };
    }

    public static void ShowToast(string senderLabel, string title, string line1, IEnumerable<string> equipmentUniqueNames)
    {
        var equipList = equipmentUniqueNames?.Where(x => !string.IsNullOrWhiteSpace(x)).Take(8).ToList() ?? new List<string>();
        Application.Current.Dispatcher.Invoke(() =>
        {
            try
            {
                _current?._autoCloseTimer.Stop();
                _current?.Close();
            }
            catch { }

            var toast = new MessengerToastWindow();
            toast.TxtSender.Text = senderLabel;
            toast.TxtTitle.Text = title;
            toast.TxtLine1.Text = line1;

            foreach (var uid in equipList)
            {
                var box = new Border
                {
                    Width = 30,
                    Height = 30,
                    CornerRadius = new CornerRadius(5),
                    Background = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#1E293B")),
                    BorderBrush = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#334155")),
                    BorderThickness = new Thickness(1),
                    Margin = new Thickness(0, 0, 4, 0)
                };
                var img = new Image { Width = 26, Height = 26, Stretch = Stretch.Uniform };
                box.Child = img;
                toast.EquipIconsPanel.Children.Add(box);
                _ = LoadIconAsync(uid, img);
            }

            var area = SystemParameters.WorkArea;
            toast.Left = area.Right - toast.Width - 16;
            toast.Top = area.Bottom - toast.Height - 16;
            _current = toast;
            toast.Show();
            toast._autoCloseTimer.Start();
        });
    }

    private static async Task LoadIconAsync(string uniqueName, Image target)
    {
        try
        {
            if (IconCache.TryGetValue(uniqueName, out var cached) && cached != null)
            {
                await target.Dispatcher.InvokeAsync(() => target.Source = cached);
                return;
            }
            var url = $"https://render.albiononline.com/v1/item/{Uri.EscapeDataString(uniqueName)}.png?size=64";
            var bytes = await IconHttp.GetByteArrayAsync(url);
            var bmp = new BitmapImage();
            using (var ms = new MemoryStream(bytes))
            {
                bmp.BeginInit();
                bmp.CacheOption = BitmapCacheOption.OnLoad;
                bmp.StreamSource = ms;
                bmp.EndInit();
                bmp.Freeze();
            }
            IconCache[uniqueName] = bmp;
            await target.Dispatcher.InvokeAsync(() => target.Source = bmp);
        }
        catch { }
    }

    private void BtnClose_Click(object sender, RoutedEventArgs e)
    {
        _autoCloseTimer.Stop();
        Close();
    }
}
