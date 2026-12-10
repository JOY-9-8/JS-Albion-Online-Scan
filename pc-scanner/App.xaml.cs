using System;
using System.IO;
using System.Windows;

namespace JSAlbionPcScanner;

public partial class App : Application
{
    protected override void OnStartup(StartupEventArgs e)
    {
        DispatcherUnhandledException += (_, ex) =>
        {
            try
            {
                string dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "JSAlbionScan");
                Directory.CreateDirectory(dir);
                File.WriteAllText(Path.Combine(dir, "crash.log"), ex.Exception.ToString());
            }
            catch { }
            MessageBox.Show(ex.Exception.Message, "JS Albion PC Scanner Error", MessageBoxButton.OK, MessageBoxImage.Error);
            ex.Handled = true;
        };
        base.OnStartup(e);
    }
}
