import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Objects;

/** Offline Android renderer. No module installation or package-name dispatch in the rendering step. */
public class MenuBake {
    static void png(Drawable d, int size, File output) throws Exception {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, size, size);
        d.draw(new Canvas(b));
        try (FileOutputStream stream = new FileOutputStream(output)) {
            if (!b.compress(Bitmap.CompressFormat.PNG, 100, stream)) throw new IllegalStateException();
        }
        b.recycle();
    }

    @SuppressWarnings({"unchecked","deprecation"})
    public static void main(String[] args) throws Exception {
        android.os.Looper.prepareMainLooper();
        Class<?> thread = Class.forName("android.app.ActivityThread");
        Object main = thread.getMethod("systemMain").invoke(null);
        Context context = (Context) thread.getMethod("getSystemContext").invoke(main);
        if (args.length > 0) {
            for (String arg : args) {
                String[] fields = arg.split(":");
                Context owner = context.createPackageContext(fields[0], 0);
                int id = owner.getResources().getIdentifier(fields[1], "drawable", fields[0]);
                png(owner.getDrawable(id), 384, new File("original",fields[2]+".png"));
            }
            return;
        }
        String base = "io.github.suzukinatsume.monoiconglass.theme.render.";
        Object glass = Class.forName(base+"GlassDrawable").getField("Companion").get(null);
        Class modes = Class.forName(base+"GlassMode");
        var from = glass.getClass().getMethod("from", Drawable.class, int.class, modes);
        for (File file : Objects.requireNonNull(new File("original").listFiles())) {
            if (!file.getName().endsWith(".png")) continue;
            Bitmap bitmap = Objects.requireNonNull(BitmapFactory.decodeFile(file.getPath()));
            Drawable raw = new BitmapDrawable(context.getResources(), bitmap);
            for (String mode : new String[]{"LIGHT", "DARK", "COLOR_DARK"}) {
                Drawable d = (Drawable) from.invoke(glass, raw, 128, Enum.valueOf(modes, mode));
                png(Objects.requireNonNull(d, file.getName()), 128, new File("menu", mode + "_" + file.getName()));
            }
            bitmap.recycle();
        }
    }
}
