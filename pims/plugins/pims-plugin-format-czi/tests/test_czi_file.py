import numpy as np
import pytest
from pims.utils import UNIT_REGISTRY
from pylibCZIrw import czi

from pims_plugin_format_czi.czi_parser.czi_file import CZIFile


@pytest.fixture
def open_czi(tmp_path, monkeypatch):
    """Open a small 2D CZI image whose `Information.Image` metadata is replaced by the given one."""

    def _open_czi(image_metadata, n_channels=1):
        path = str(tmp_path / "image.czi")
        with czi.create_czi(path) as document:
            for c in range(n_channels):
                document.write(np.zeros((32, 32, 1), dtype=np.uint8), plane={"C": c})

        metadata = {"ImageDocument": {"Metadata": {"Information": {"Image": image_metadata}}}}
        monkeypatch.setattr(czi.CziReader, "metadata", property(lambda _: metadata))
        return CZIFile(path)

    return _open_czi


def nanometers(value):
    return value * UNIT_REGISTRY.Quantity("nm")


def test_emission_wavelength_without_excitation(open_czi):
    channel = {"@Id": "Channel:0", "@Name": "DAPI", "EmissionWavelength": "465"}
    czi_file = open_czi({"Dimensions": {"Channels": {"Channel": channel}}})

    assert czi_file.channel_emission_wavelength(0) == nanometers(465)
    assert czi_file.channel_excitation_wavelength(0) is None


def test_emission_and_excitation_wavelengths(open_czi):
    channels = [
        {"@Name": "DAPI", "ExcitationWavelength": "353", "EmissionWavelength": "465"},
        {"@Name": "EGFP", "ExcitationWavelength": "493", "EmissionWavelength": "517"},
    ]
    czi_file = open_czi({"Dimensions": {"Channels": {"Channel": channels}}}, n_channels=2)

    assert [czi_file.channel_excitation_wavelength(c) for c in range(2)] == [nanometers(353), nanometers(493)]
    assert [czi_file.channel_emission_wavelength(c) for c in range(2)] == [nanometers(465), nanometers(517)]


@pytest.mark.parametrize("channel, name", [
    ({"@Id": "Channel:0", "@Name": "DAPI"}, "DAPI"),
    ({"@Id": "Channel:0", "Fluor": "Alexa Fluor 488"}, "Alexa Fluor 488"),
    ({"@Id": "Channel:0"}, "Channel:0"),
])
def test_channel_name_without_z_positions(open_czi, channel, name):
    czi_file = open_czi({"Dimensions": {"Channels": {"Channel": channel}}})

    assert czi_file.channel_name(0) == name


def test_channel_metadata_without_dimensions(open_czi):
    czi_file = open_czi({"SizeC": "1"})

    assert czi_file.channel_name(0) is None
    assert czi_file.channel_emission_wavelength(0) is None
    assert czi_file.channel_excitation_wavelength(0) is None
