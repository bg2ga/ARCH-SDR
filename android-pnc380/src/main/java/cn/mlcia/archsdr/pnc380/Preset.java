package cn.mlcia.archsdr.pnc380;

public final class Preset {
    public final String id;
    public final String name;
    public final String shortName;
    public final String category;
    public final String categoryName;
    public final String subcategory;
    public final String description;
    public final String profile;
    public final long freq;
    public final String mode;
    public final int lowCut;
    public final int highCut;
    public final String squelchMode;
    public final int squelchDb;
    public final boolean local;

    public Preset(String id, String name, String shortName, String category, String categoryName,
                  String subcategory, String description, String profile, long freq, String mode,
                  int lowCut, int highCut, String squelchMode, int squelchDb) {
        this(id, name, shortName, category, categoryName, subcategory, description,
                profile, freq, mode, lowCut, highCut, squelchMode, squelchDb, false);
    }

    public Preset(String id, String name, String shortName, String category, String categoryName,
                  String subcategory, String description, String profile, long freq, String mode,
                  int lowCut, int highCut, String squelchMode, int squelchDb, boolean local) {
        this.id = id;
        this.name = name;
        this.shortName = shortName;
        this.category = category;
        this.categoryName = categoryName;
        this.subcategory = subcategory;
        this.description = description;
        this.profile = profile;
        this.freq = freq;
        this.mode = mode;
        this.lowCut = lowCut;
        this.highCut = highCut;
        this.squelchMode = squelchMode;
        this.squelchDb = squelchDb;
        this.local = local;
    }
}
