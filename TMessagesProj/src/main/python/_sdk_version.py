__version__ = "1.4.6.5"
version = (1, 4, 6, 5)
version_str = __version__

__beta__ = False
beta = False


class X:
    BUILD_VERSION = 999999


class SafeModeImporter:
    INSTANCE = None

    def find_spec(self, fullname, path=None, target=None):
        return None

    @staticmethod
    def c(*args, **kwargs):
        return True


class Z:
    @staticmethod
    def c(*args, **kwargs):
        return True


SafeModeImporter.INSTANCE = SafeModeImporter()
