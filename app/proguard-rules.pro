# Room génère ses implémentations par KSP et les charge par réflexion sur le nom de classe.
-keep class fr.hanzicoach.data.catalog.CatalogDatabase_Impl { *; }
-keep class fr.hanzicoach.data.progress.ProgressDatabase_Impl { *; }

# Les entités et projections Room sont instanciées par le code généré ; leurs noms de champs
# doivent survivre à l'obfuscation pour correspondre aux colonnes.
-keep class fr.hanzicoach.data.catalog.** { *; }
-keep class fr.hanzicoach.data.progress.** { *; }

# Le domaine est sérialisé dans les sauvegardes JSON par nom de constante d'énumération.
-keepclassmembers enum fr.hanzicoach.domain.** { *; }
